package errortracking_test

import (
	"bufio"
	"bytes"
	"compress/gzip"
	"encoding/json"
	"errors"
	"io"
	"log/slog"
	"net/http"
	"net/http/httptest"
	"os"
	"os/exec"
	"path/filepath"
	"runtime/debug"
	"strconv"
	"strings"
	"sync"
	"testing"
	"time"

	"github.com/duxet/netmon/errortracking"
)

// tracker is an error tracker that keeps the envelopes it is sent.
type tracker struct {
	*httptest.Server

	mu        sync.Mutex
	envelopes []envelope
}

type envelope struct {
	path   string
	auth   string
	header map[string]any
	items  []item
}

type item struct {
	header  map[string]any
	payload []byte
}

func newTracker(t *testing.T) *tracker {
	t.Helper()
	tr := &tracker{}
	tr.Server = httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		body := io.Reader(r.Body)
		if r.Header.Get("Content-Encoding") == "gzip" {
			gz, err := gzip.NewReader(r.Body)
			if err != nil {
				http.Error(w, err.Error(), http.StatusBadRequest)
				return
			}
			body = gz
		}
		e, err := parseEnvelope(body)
		if err != nil {
			http.Error(w, err.Error(), http.StatusBadRequest)
			return
		}
		e.path, e.auth = r.URL.Path, r.Header.Get("X-Sentry-Auth")
		tr.mu.Lock()
		tr.envelopes = append(tr.envelopes, e)
		tr.mu.Unlock()
		w.Header().Set("Retry-After", "7")
		w.Header().Set("Content-Type", "application/json")
		_, _ = io.WriteString(w, `{"id":"1"}`)
	}))
	t.Cleanup(tr.Close)
	return tr
}

// dsn is the DSN of the tracker's project 42.
func (tr *tracker) dsn() string {
	return "http://public@" + strings.TrimPrefix(tr.URL, "http://") + "/42"
}

// events are the events the tracker was sent.
func (tr *tracker) events(t *testing.T) []map[string]any {
	t.Helper()
	tr.mu.Lock()
	defer tr.mu.Unlock()
	var events []map[string]any
	for _, e := range tr.envelopes {
		if e.path != "/api/42/envelope/" {
			t.Errorf("envelope sent to %s, want /api/42/envelope/", e.path)
		}
		if !strings.Contains(e.auth, "sentry_key=public") {
			t.Errorf("envelope sent with X-Sentry-Auth %q, want the project's key", e.auth)
		}
		for _, it := range e.items {
			if it.header["type"] != "event" {
				continue
			}
			var event map[string]any
			if err := json.Unmarshal(it.payload, &event); err != nil {
				t.Fatalf("event %s: %v", it.payload, err)
			}
			events = append(events, event)
		}
	}
	return events
}

func parseEnvelope(r io.Reader) (envelope, error) {
	var e envelope
	reader := bufio.NewReader(r)
	line, err := reader.ReadBytes('\n')
	if err != nil && !errors.Is(err, io.EOF) {
		return e, err
	}
	if err := json.Unmarshal(bytes.TrimSpace(line), &e.header); err != nil {
		return e, err
	}
	for {
		line, err := reader.ReadBytes('\n')
		if len(bytes.TrimSpace(line)) == 0 {
			if errors.Is(err, io.EOF) {
				return e, nil
			}
			if err != nil {
				return e, err
			}
			continue
		}
		var it item
		if err := json.Unmarshal(bytes.TrimSpace(line), &it.header); err != nil {
			return e, err
		}
		if length, ok := it.header["length"].(float64); ok {
			it.payload = make([]byte, int(length))
			if _, err := io.ReadFull(reader, it.payload); err != nil {
				return e, err
			}
		} else {
			it.payload, err = reader.ReadBytes('\n')
			if err != nil && !errors.Is(err, io.EOF) {
				return e, err
			}
			it.payload = bytes.TrimSpace(it.payload)
		}
		e.items = append(e.items, it)
	}
}

func newErrorTracker(t *testing.T, dsn string) *errortracking.Tracker {
	t.Helper()
	tracker, err := errortracking.New(dsn, "netmon@1.2.3")
	if err != nil {
		t.Fatal(err)
	}
	return tracker
}

func flush(t *testing.T, tracker *errortracking.Tracker) {
	t.Helper()
	if !tracker.Flush(10 * time.Second) {
		t.Fatal("the tracker wasn't sent the errors in time")
	}
}

// get returns the value at the path of keys in v, a decoded JSON value.
func get(v any, keys ...any) any {
	for _, key := range keys {
		switch key := key.(type) {
		case string:
			m, _ := v.(map[string]any)
			v = m[key]
		case int:
			list, _ := v.([]any)
			if key < 0 {
				key += len(list)
			}
			if key < 0 || key >= len(list) {
				return nil
			}
			v = list[key]
		}
	}
	return v
}

func TestNoDSN(t *testing.T) {
	tracker, err := errortracking.New("", "netmon@1.2.3")
	if err != nil || tracker != nil {
		t.Fatalf("New without a DSN = %v, %v, want no tracker", tracker, err)
	}
	// A nil tracker does nothing.
	next := slog.NewTextHandler(io.Discard, nil)
	if tracker.Handler(next) != next {
		t.Error("a nil tracker's Handler should be the handler it is given")
	}
	if !tracker.Flush(time.Second) || tracker.ReportCrashes(filepath.Join(t.TempDir(), "crash.log")) != nil {
		t.Error("a nil tracker should have nothing to flush or report")
	}
}

func TestParseDSN(t *testing.T) {
	if err := errortracking.ParseDSN("https://key@rustrak.example.com/1"); err != nil {
		t.Errorf("ParseDSN of a DSN: %v", err)
	}
	for _, dsn := range []string{"rustrak.example.com", "https://rustrak.example.com/1", "https://key@rustrak.example.com", "ftp://key@host/1"} {
		if err := errortracking.ParseDSN(dsn); err == nil {
			t.Errorf("ParseDSN(%q) = nil, want an error", dsn)
		}
	}
}

func TestHandler(t *testing.T) {
	server := newTracker(t)
	tracker := newErrorTracker(t, server.dsn())

	var log bytes.Buffer
	logger := slog.New(tracker.Handler(slog.NewTextHandler(&log, &slog.HandlerOptions{Level: slog.LevelInfo})))
	logger.Debug("Not logged")
	logger.Info("Started", "port", 2137)
	logger.With("component", "storage").WithGroup("compaction").
		Error("Failed to compact flows", "err", errors.New("disk full"), "rows", 3)
	flush(t, tracker)

	if !strings.Contains(log.String(), "Failed to compact flows") || !strings.Contains(log.String(), "port=2137") {
		t.Errorf("the log has %q, want both records", log.String())
	}

	events := server.events(t)
	if len(events) != 1 {
		t.Fatalf("the tracker was sent %d events, want the error's", len(events))
	}
	event := events[0]
	for _, c := range []struct {
		keys []any
		want any
	}{
		{[]any{"level"}, "error"},
		{[]any{"release"}, "netmon@1.2.3"},
		{[]any{"exception", 0, "type"}, "Failed to compact flows"},
		{[]any{"exception", 0, "value"}, "disk full"},
		{[]any{"contexts", "log", "component"}, "storage"},
		{[]any{"contexts", "log", "compaction.err"}, "disk full"},
		{[]any{"contexts", "log", "compaction.rows"}, float64(3)},
		{[]any{"exception", 0, "stacktrace", "frames", -1, "module"}, "github.com/duxet/netmon/errortracking_test"},
		{[]any{"exception", 0, "stacktrace", "frames", -1, "function"}, "TestHandler"},
		{[]any{"exception", 0, "stacktrace", "frames", -1, "in_app"}, true},
		{[]any{"breadcrumbs", -1, "message"}, "Started"},
		{[]any{"breadcrumbs", -1, "level"}, "info"},
		{[]any{"breadcrumbs", -1, "data", "port"}, float64(2137)},
	} {
		if got := get(event, c.keys...); got != c.want {
			t.Errorf("event %v = %v, want %v", c.keys, got, c.want)
		}
	}
	if n := len(get(event, "breadcrumbs").([]any)); n != 1 {
		t.Errorf("event has %d breadcrumbs, want the record that was logged before it", n)
	}
}

// TestMain crashes, as netmon would, when the crash test runs it again.
func TestMain(m *testing.M) {
	if path := os.Getenv("ERRORTRACKING_CRASH_FILE"); path != "" {
		tracker, err := errortracking.New(os.Getenv("ERRORTRACKING_DSN"), "netmon@1.2.3")
		if err != nil {
			panic(err)
		}
		if err := tracker.ReportCrashes(path); err != nil {
			panic(err)
		}
		crash()
	}
	os.Exit(m.Run())
}

func crash() {
	var devices map[string]int
	devices["router"]++
}

func TestReportCrashes(t *testing.T) {
	server := newTracker(t)
	path := filepath.Join(t.TempDir(), "crash.log")

	cmd := exec.Command(os.Args[0], "-test.run=^$")
	cmd.Env = append(os.Environ(), "ERRORTRACKING_CRASH_FILE="+path, "ERRORTRACKING_DSN="+server.dsn())
	if out, err := cmd.CombinedOutput(); err == nil || !strings.Contains(string(out), "assignment to entry in nil map") {
		t.Fatalf("the test didn't crash: %v\n%s", err, out)
	}
	output, err := os.ReadFile(path)
	if err != nil || !strings.HasPrefix(string(output), "panic: assignment to entry in nil map") {
		t.Fatalf("the crash file has %q, %v; want what the runtime wrote about the crash", output, err)
	}
	if events := server.events(t); len(events) != 0 {
		t.Fatalf("the crash was sent while netmon crashed: %v", events)
	}

	// netmon sends it when it starts again.
	tracker := newErrorTracker(t, server.dsn())
	if err := tracker.ReportCrashes(path); err != nil {
		t.Fatal(err)
	}
	t.Cleanup(func() { _ = debug.SetCrashOutput(nil, debug.CrashOptions{}) })
	flush(t, tracker)

	events := server.events(t)
	if len(events) != 1 {
		t.Fatalf("the tracker was sent %d events, want the crash's", len(events))
	}
	event := events[0]
	for _, c := range []struct {
		keys []any
		want any
	}{
		{[]any{"level"}, "fatal"},
		{[]any{"exception", 0, "type"}, "panic"},
		{[]any{"exception", 0, "value"}, "assignment to entry in nil map"},
		{[]any{"exception", 0, "mechanism", "handled"}, false},
		{[]any{"exception", 0, "stacktrace", "frames", -1, "module"}, "github.com/duxet/netmon/errortracking_test"},
		{[]any{"exception", 0, "stacktrace", "frames", -1, "function"}, "crash"},
		{[]any{"exception", 0, "stacktrace", "frames", -1, "in_app"}, true},
		{[]any{"exception", 0, "stacktrace", "frames", -2, "function"}, "TestMain"},
		{[]any{"contexts", "crash", "output"}, string(output)},
	} {
		if got := get(event, c.keys...); got != c.want {
			t.Errorf("event %v = %v, want %v", c.keys, got, c.want)
		}
	}
	line, _ := get(event, "exception", 0, "stacktrace", "frames", -1, "lineno").(float64)
	if file, _ := get(event, "exception", 0, "stacktrace", "frames", -1, "abs_path").(string); !strings.HasSuffix(file, "tracker_test.go") || line == 0 {
		t.Errorf("the crash's frame is at %s:%v, want a line of tracker_test.go", file, line)
	}

	// A crash is sent once.
	if output, err := os.ReadFile(path); err != nil || len(output) != 0 {
		t.Errorf("the crash file has %q, %v after the crash was sent, want nothing", output, err)
	}
}

func TestForward(t *testing.T) {
	server := newTracker(t)
	tracker := newErrorTracker(t, server.dsn())

	// The web UI's SDK has a DSN of its own, which netmon replaces.
	event := `{"event_id":"9ec79c33ec9942ab8353589fcb2e04dc","exception":{"values":[{"type":"TypeError","value":"x is undefined"}]},"platform":"javascript"}`
	sent := `{"event_id":"9ec79c33ec9942ab8353589fcb2e04dc","sent_at":"2026-12-03T10:00:00.000Z","dsn":"https://netmon@netmon.invalid/1","sdk":{"name":"sentry.javascript.browser","version":"10.0.0"}}` + "\n" +
		`{"type":"event","length":` + strconv.Itoa(len(event)) + `}` + "\n" + event + "\n"
	answer, err := tracker.Forward(t.Context(), []byte(sent))
	if err != nil {
		t.Fatal(err)
	}
	if answer.Status != http.StatusOK || answer.Header.Get("Retry-After") != "7" || string(answer.Body) != `{"id":"1"}` {
		t.Errorf("Forward answered %d %v %s, want the tracker's answer", answer.Status, answer.Header, answer.Body)
	}

	server.mu.Lock()
	envelopes := server.envelopes
	server.mu.Unlock()
	if len(envelopes) != 1 {
		t.Fatalf("the tracker was sent %d envelopes, want 1", len(envelopes))
	}
	if got := envelopes[0].header["dsn"]; got != server.dsn() {
		t.Errorf("the envelope's header names the DSN %v, want the tracker's %s", got, server.dsn())
	}
	if got := get(envelopes[0].header, "sdk", "name"); got != "sentry.javascript.browser" {
		t.Errorf("the envelope's header names the SDK %v, want it kept", got)
	}
	if events := server.events(t); len(events) != 1 || get(events[0], "exception", "values", 0, "value") != "x is undefined" {
		t.Errorf("the tracker was sent %v, want the web UI's event", events)
	}

	for _, body := range []string{"", "not json\n{}", "[]\n", "null\n"} {
		if _, err := tracker.Forward(t.Context(), []byte(body)); !errors.Is(err, errortracking.ErrInvalidEnvelope) {
			t.Errorf("Forward(%q) = %v, want ErrInvalidEnvelope", body, err)
		}
	}
}
