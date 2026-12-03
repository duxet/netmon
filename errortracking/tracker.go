// Package errortracking sends netmon's errors to an error tracker that takes
// what Sentry's SDKs send, such as Rustrak, GlitchTip or Sentry itself: the
// errors netmon logs, its crashes, and the errors of the web UI, which reach
// the tracker through netmon.
package errortracking

import (
	"context"
	"errors"
	"log/slog"
	"slices"
	"strings"
	"time"

	"github.com/getsentry/sentry-go"
)

// module is the path of netmon's Go module: the frames of a stack in its
// packages are netmon's own code, the others its dependencies'.
const module = "github.com/duxet/netmon"

// Tracker sends errors to a project of an error tracker. Its methods do
// nothing on a nil *Tracker, which is what New returns without a DSN.
type Tracker struct {
	hub *sentry.Hub
	dsn *sentry.Dsn
}

// ParseDSN checks that dsn is the DSN of a project, such as
// https://<key>@rustrak.example.com/1.
func ParseDSN(dsn string) error {
	_, err := sentry.NewDsn(dsn)
	if parseErr, ok := errors.AsType[*sentry.DsnParseError](err); ok {
		return errors.New(parseErr.Message)
	}
	return err
}

// New returns a tracker that sends errors to the project of dsn, saying they
// come from release, or nil when dsn is empty.
func New(dsn, release string) (*Tracker, error) {
	if dsn == "" {
		return nil, nil
	}
	parsed, err := sentry.NewDsn(dsn)
	if err != nil {
		return nil, err
	}
	client, err := sentry.NewClient(sentry.ClientOptions{
		Dsn:     dsn,
		Release: release,
		// Errors are all netmon sends: no reports about the events the SDK
		// dropped, which not every tracker takes.
		DisableClientReports: true,
	})
	if err != nil {
		return nil, err
	}
	return &Tracker{hub: sentry.NewHub(client, sentry.NewScope()), dsn: parsed}, nil
}

// Host is the address of the error tracker, without the project's key.
func (t *Tracker) Host() string {
	if t == nil {
		return ""
	}
	return t.dsn.GetAPIURL().Host
}

// Flush waits until the errors that are on their way have been sent, for
// at most timeout, and reports whether they were.
func (t *Tracker) Flush(timeout time.Duration) bool {
	if t == nil {
		return true
	}
	return t.hub.Flush(timeout)
}

// Handler returns a handler of log records that passes them on to next, and
// sends errors to the tracker, along with the less severe records logged
// before them.
func (t *Tracker) Handler(next slog.Handler) slog.Handler {
	if t == nil {
		return next
	}
	return &handler{tracker: t, next: next}
}

// handler sends records of errors to the tracker as events, and keeps the
// others as breadcrumbs, which the next event takes along. It sees the
// records next logs, as it asks next whether a level is enabled.
type handler struct {
	tracker *Tracker
	next    slog.Handler
	// attrs are those of WithAttrs, each with the groups it is in.
	attrs []groupedAttr
	// groups are the groups of WithGroup, which the record's own attributes
	// are in.
	groups []string
}

type groupedAttr struct {
	groups []string
	attr   slog.Attr
}

func (h *handler) Enabled(ctx context.Context, level slog.Level) bool {
	return h.next.Enabled(ctx, level)
}

func (h *handler) Handle(ctx context.Context, r slog.Record) error {
	err := h.next.Handle(ctx, r)

	data := map[string]any{}
	var errs []error
	for _, a := range h.attrs {
		errs = flatten(data, errs, a.groups, a.attr)
	}
	r.Attrs(func(a slog.Attr) bool {
		errs = flatten(data, errs, h.groups, a)
		return true
	})

	if r.Level >= slog.LevelError {
		h.tracker.capture(r, data, errs)
	} else {
		h.tracker.hub.AddBreadcrumb(&sentry.Breadcrumb{
			Category:  "log",
			Level:     breadcrumbLevel(r.Level),
			Message:   r.Message,
			Data:      data,
			Timestamp: r.Time,
		}, nil)
	}
	return err
}

func (h *handler) WithAttrs(attrs []slog.Attr) slog.Handler {
	if len(attrs) == 0 {
		return h
	}
	c := *h
	c.next = h.next.WithAttrs(attrs)
	c.attrs = slices.Clip(h.attrs)
	for _, a := range attrs {
		c.attrs = append(c.attrs, groupedAttr{groups: h.groups, attr: a})
	}
	return &c
}

func (h *handler) WithGroup(name string) slog.Handler {
	if name == "" {
		return h
	}
	c := *h
	c.next = h.next.WithGroup(name)
	c.groups = append(slices.Clip(h.groups), name)
	return &c
}

// flatten adds a to data, under its key prefixed with its groups and
// separated by dots, as the text log writes it, and returns errs with the
// errors among its values.
func flatten(data map[string]any, errs []error, groups []string, a slog.Attr) []error {
	v := a.Value.Resolve()
	if v.Kind() == slog.KindGroup {
		if a.Key != "" {
			groups = append(slices.Clip(groups), a.Key)
		}
		for _, member := range v.Group() {
			errs = flatten(data, errs, groups, member)
		}
		return errs
	}
	if a.Key == "" {
		return errs
	}

	key := strings.Join(append(slices.Clip(groups), a.Key), ".")
	switch v.Kind() {
	case slog.KindBool, slog.KindInt64, slog.KindUint64, slog.KindFloat64:
		data[key] = v.Any()
	case slog.KindAny:
		if err, ok := v.Any().(error); ok && err != nil {
			errs = append(errs, err)
			data[key] = err.Error()
			break
		}
		data[key] = v.String()
	default:
		data[key] = v.String()
	}
	return errs
}

// capture sends an error that was logged, with the attributes of its record
// in data, and the errors among them in errs. The exception is called
// r.Message, which trackers name issues by, and has the stack it was logged
// from.
func (t *Tracker) capture(r slog.Record, data map[string]any, errs []error) {
	var messages []string
	for _, err := range errs {
		messages = append(messages, err.Error())
	}

	event := sentry.NewEvent()
	event.Level = sentry.LevelError
	event.Timestamp = r.Time
	if len(data) > 0 {
		event.Contexts["log"] = data
	}
	event.Exception = []sentry.Exception{{
		Type:       r.Message,
		Value:      strings.Join(messages, "; "),
		Stacktrace: loggedFrom(sentry.NewStacktrace()),
	}}
	t.hub.CaptureEvent(event)
}

// loggedFrom leaves the frames of logging, which a stack taken while a
// record is handled ends with, out of stack, and marks which frames are
// netmon's.
func loggedFrom(stack *sentry.Stacktrace) *sentry.Stacktrace {
	if stack == nil {
		return nil
	}
	frames := stack.Frames
	for len(frames) > 0 {
		last := frames[len(frames)-1].Module
		if last != "log/slog" && last != module+"/errortracking" {
			break
		}
		frames = frames[:len(frames)-1]
	}
	for i := range frames {
		frames[i].InApp = inApp(frames[i].Module)
	}
	stack.Frames = frames
	return stack
}

// inApp reports whether the package at path is netmon's own.
func inApp(path string) bool {
	return path == "main" || path == module || strings.HasPrefix(path, module+"/")
}

func breadcrumbLevel(level slog.Level) sentry.Level {
	switch {
	case level >= slog.LevelWarn:
		return sentry.LevelWarning
	case level >= slog.LevelInfo:
		return sentry.LevelInfo
	default:
		return sentry.LevelDebug
	}
}
