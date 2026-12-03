package api

import (
	"io"
	"net/http"
	"net/http/httptest"
	"strings"
	"testing"

	"github.com/duxet/netmon/errortracking"
	"github.com/gofiber/fiber/v3"
)

// browserEnvelope is an error as the web UI's SDK sends it, with the DSN it
// is given, which isn't the tracker's.
const browserEnvelope = `{"event_id":"9ec79c33ec9942ab8353589fcb2e04dc","dsn":"https://netmon@netmon.invalid/1"}
{"type":"event"}
{"event_id":"9ec79c33ec9942ab8353589fcb2e04dc","exception":{"values":[{"type":"TypeError","value":"x is undefined"}]}}
`

// sendErrors posts body to /api/errors as the web UI's SDK does, from a page
// of netmon's.
func sendErrors(t *testing.T, app *fiber.App, body string) *http.Response {
	t.Helper()
	req := httptest.NewRequest(fiber.MethodPost, "/api/errors", strings.NewReader(body))
	req.Header.Set("Content-Type", "text/plain;charset=UTF-8")
	req.Header.Set("Sec-Fetch-Site", "same-origin")
	resp, err := app.Test(req, fiber.TestConfig{Timeout: 0})
	if err != nil {
		t.Fatal(err)
	}
	t.Cleanup(func() { _ = resp.Body.Close() })
	return resp
}

func TestWithoutErrorTracker(t *testing.T) {
	app, _ := newTestApp(t)

	var dto StatusDTO
	get(t, app, "/api/status", &dto)
	if dto.ErrorTracking {
		t.Error("status says errors are tracked, without an error tracker")
	}
	// The web UI's routes answer GET alone.
	if resp := sendErrors(t, app, browserEnvelope); resp.StatusCode != fiber.StatusNotFound && resp.StatusCode != fiber.StatusMethodNotAllowed {
		t.Errorf("POST /api/errors = %d without an error tracker, want it not served", resp.StatusCode)
	}
}

func TestErrorsArePassedOnToTheTracker(t *testing.T) {
	var path, auth, body string
	server := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		data, _ := io.ReadAll(r.Body)
		path, auth, body = r.URL.Path, r.Header.Get("X-Sentry-Auth"), string(data)
		// The tracker takes no more for a minute.
		w.Header().Set("Retry-After", "60")
		w.Header().Set("X-Sentry-Rate-Limits", "60:error:project")
		w.Header().Set("Set-Cookie", "tracker=1")
		w.WriteHeader(http.StatusTooManyRequests)
	}))
	defer server.Close()
	dsn := "http://k3y@" + strings.TrimPrefix(server.URL, "http://") + "/7"
	tracker, err := errortracking.New(dsn, "netmon@test")
	if err != nil {
		t.Fatal(err)
	}
	app, _ := newTestAppWith(t, Options{ErrorTracker: tracker})

	var dto StatusDTO
	get(t, app, "/api/status", &dto)
	if !dto.ErrorTracking {
		t.Error("status says errors aren't tracked, with an error tracker")
	}

	resp := sendErrors(t, app, browserEnvelope)
	if resp.StatusCode != fiber.StatusTooManyRequests || resp.Header.Get("Retry-After") != "60" ||
		resp.Header.Get("X-Sentry-Rate-Limits") != "60:error:project" {
		t.Errorf("POST /api/errors = %d %v, want the tracker's answer, for the SDK to wait", resp.StatusCode, resp.Header)
	}
	if resp.Header.Get("Set-Cookie") != "" {
		t.Error("the tracker's cookie was passed on to the browser")
	}
	if path != "/api/7/envelope/" || !strings.Contains(auth, "sentry_key=k3y") {
		t.Errorf("the tracker was sent the errors at %s with X-Sentry-Auth %q, want its project's envelopes, with the key", path, auth)
	}
	if !strings.Contains(body, `"dsn":"`+dsn+`"`) || !strings.Contains(body, "x is undefined") {
		t.Errorf("the tracker was sent %q, want the errors with its own DSN", body)
	}

	if resp := sendErrors(t, app, "not an envelope"); resp.StatusCode != fiber.StatusBadRequest {
		t.Errorf("POST /api/errors of something else = %d, want 400", resp.StatusCode)
	}
	if resp := sendErrors(t, app, `{}`+"\n"+strings.Repeat("x", errortracking.MaxEnvelope)); resp.StatusCode != fiber.StatusRequestEntityTooLarge {
		t.Errorf("POST /api/errors of too much = %d, want 413", resp.StatusCode)
	}

	server.Close()
	if resp := sendErrors(t, app, browserEnvelope); resp.StatusCode != fiber.StatusBadGateway {
		t.Errorf("POST /api/errors while the tracker is down = %d, want 502", resp.StatusCode)
	}
}
