package errortracking

import (
	"bytes"
	"context"
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"net/http"
	"time"
)

// MaxEnvelope bounds what the web UI sends at once. Its reports of errors are
// a few kilobytes.
const MaxEnvelope = 1 << 20

// forwardTimeout bounds how long passing an envelope on may take.
const forwardTimeout = 10 * time.Second

// ErrInvalidEnvelope is an envelope that isn't one: its first line isn't a
// JSON object.
var ErrInvalidEnvelope = errors.New("not an envelope of Sentry's SDK")

// Answer is the error tracker's answer to an envelope.
type Answer struct {
	Status int
	// Header has the headers the SDK reads: how long to wait before sending
	// more, when the tracker limits how many errors it takes.
	Header http.Header
	Body   []byte
}

// answerHeaders are the headers of the tracker's answer that the SDK reads.
var answerHeaders = []string{"Content-Type", "Retry-After", "X-Sentry-Rate-Limits"}

var forwardClient = &http.Client{Timeout: forwardTimeout}

// Forward sends an envelope, which the web UI's SDK sends to netmon instead
// of to the error tracker, on to the tracker's project, and returns its
// answer. The browser doesn't need to reach the tracker, or know its DSN: the
// envelope goes to the project of the tracker's, whichever its header names.
func (t *Tracker) Forward(ctx context.Context, envelope []byte) (*Answer, error) {
	if t == nil {
		return nil, errors.New("netmon has no error tracker")
	}
	first, items, _ := bytes.Cut(envelope, []byte("\n"))
	var header map[string]json.RawMessage
	if err := json.Unmarshal(first, &header); err != nil || header == nil {
		return nil, ErrInvalidEnvelope
	}
	dsn, err := json.Marshal(t.dsn.String())
	if err != nil {
		return nil, err
	}
	header["dsn"] = dsn
	if first, err = json.Marshal(header); err != nil {
		return nil, err
	}
	body := append(append(first, '\n'), items...)

	request, err := http.NewRequestWithContext(ctx, http.MethodPost, t.dsn.GetAPIURL().String(), bytes.NewReader(body))
	if err != nil {
		return nil, err
	}
	request.Header.Set("Content-Type", "application/x-sentry-envelope")
	request.Header.Set("X-Sentry-Auth", t.auth())

	response, err := forwardClient.Do(request)
	if err != nil {
		return nil, err
	}
	defer response.Body.Close()
	answer, err := io.ReadAll(io.LimitReader(response.Body, 64<<10))
	if err != nil {
		return nil, err
	}

	headers := http.Header{}
	for _, name := range answerHeaders {
		if value := response.Header.Get(name); value != "" {
			headers.Set(name, value)
		}
	}
	return &Answer{Status: response.StatusCode, Header: headers, Body: answer}, nil
}

// auth is the X-Sentry-Auth header that authenticates envelopes with the
// project's key, as not every tracker reads the DSN in their header.
func (t *Tracker) auth() string {
	auth := fmt.Sprintf("Sentry sentry_version=7, sentry_client=netmon, sentry_key=%s", t.dsn.GetPublicKey())
	if secret := t.dsn.GetSecretKey(); secret != "" {
		auth += ", sentry_secret=" + secret
	}
	return auth
}
