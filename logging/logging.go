// Package logging sets up netmon's log, whose level can change while netmon
// runs.
package logging

import (
	"log/slog"
	"os"
	"strings"
)

// Levels are the names of the levels, least severe first.
var Levels = []string{"debug", "info", "warn", "error"}

var level = new(slog.LevelVar)

// Setup makes the default logger, and the standard library's log package,
// write lines of text to standard error, leaving out messages less severe
// than the level named. With wrap, the records go through the handler it
// returns for the one that writes them, such as one that also sends errors
// to an error tracker.
func Setup(name string, wrap func(slog.Handler) slog.Handler) {
	SetLevel(name)
	var handler slog.Handler = slog.NewTextHandler(os.Stderr, &slog.HandlerOptions{Level: level})
	if wrap != nil {
		handler = wrap(handler)
	}
	slog.SetDefault(slog.New(handler))
}

// SetLevel changes the level of the log. Names that aren't one of Levels,
// in any case, leave it at info.
func SetLevel(name string) {
	l, ok := Parse(name)
	if !ok {
		l = slog.LevelInfo
	}
	level.Set(l)
}

// Parse returns the level named, one of Levels in any case.
func Parse(name string) (slog.Level, bool) {
	switch strings.ToLower(strings.TrimSpace(name)) {
	case "debug":
		return slog.LevelDebug, true
	case "info":
		return slog.LevelInfo, true
	case "warn":
		return slog.LevelWarn, true
	case "error":
		return slog.LevelError, true
	}
	return 0, false
}
