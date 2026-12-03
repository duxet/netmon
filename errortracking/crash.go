package errortracking

import (
	"bytes"
	"os"
	"runtime/debug"
	"slices"
	"strconv"
	"strings"
	"time"

	"github.com/getsentry/sentry-go"
)

// maxCrashOutput bounds how much of what the Go runtime wrote about a crash
// is sent along with it. The goroutine that crashed comes first.
const maxCrashOutput = 64 << 10

// ReportCrashes sends the crash the Go runtime wrote to path, when netmon
// last crashed, and has it write the next one there. A crash, an unhandled
// panic or another fatal error in any goroutine, ends netmon before anything
// can be sent, so it is sent when netmon starts again.
func (t *Tracker) ReportCrashes(path string) error {
	if t == nil {
		return nil
	}
	if output, err := os.ReadFile(path); err == nil && len(bytes.TrimSpace(output)) > 0 {
		at := time.Now()
		if info, err := os.Stat(path); err == nil {
			at = info.ModTime()
		}
		t.hub.CaptureEvent(crashEvent(string(output), at))
	}

	file, err := os.OpenFile(path, os.O_WRONLY|os.O_CREATE|os.O_TRUNC, 0o600)
	if err != nil {
		return err
	}
	// The runtime keeps a copy of the file descriptor.
	defer file.Close()
	return debug.SetCrashOutput(file, debug.CrashOptions{})
}

// crashEvent is the event about a crash the Go runtime wrote output about at
// the time at, such as:
//
//	panic: runtime error: index out of range [3] with length 3
//
//	goroutine 1 [running]:
//	main.main()
//		github.com/duxet/netmon/main.go:12 +0x1d
func crashEvent(output string, at time.Time) *sentry.Event {
	lines := strings.Split(strings.ReplaceAll(output, "\r\n", "\n"), "\n")
	var title string
	for _, line := range lines {
		if title = strings.TrimSpace(line); title != "" {
			break
		}
	}
	kind, value := title, ""
	for _, prefix := range []string{"panic", "fatal error"} {
		if rest, ok := strings.CutPrefix(title, prefix+": "); ok {
			kind, value = prefix, rest
			break
		}
	}

	if len(output) > maxCrashOutput {
		output = output[:maxCrashOutput] + "\n…"
	}

	handled := false
	event := sentry.NewEvent()
	event.Level = sentry.LevelFatal
	event.Timestamp = at
	event.Contexts["crash"] = sentry.Context{"output": output}
	event.Exception = []sentry.Exception{{
		Type:       kind,
		Value:      value,
		Stacktrace: crashStack(lines),
		Mechanism:  &sentry.Mechanism{Type: "crash", Handled: &handled},
	}}
	return event
}

// crashStack reads the stack of the goroutine that crashed, the first one in
// the lines of the runtime's output, with the calls of the runtime itself
// left out. It is nil when there is none.
func crashStack(lines []string) *sentry.Stacktrace {
	start := slices.IndexFunc(lines, func(line string) bool {
		return strings.HasPrefix(line, "goroutine ") && strings.HasSuffix(strings.TrimSpace(line), ":")
	})
	if start < 0 {
		return nil
	}

	var frames []sentry.Frame
	for i := start + 1; i < len(lines); i++ {
		line := strings.TrimRight(lines[i], " \r")
		if line == "" {
			break
		}
		// A function's line comes before the tab-indented line of its file.
		if strings.HasPrefix(line, "\t") || strings.HasPrefix(line, "...") {
			continue
		}
		frame := crashFrame(line)
		if i+1 < len(lines) && strings.HasPrefix(lines[i+1], "\t") {
			i++
			setLocation(&frame, lines[i])
		}
		if !runtimeFrame(frame) {
			frames = append(frames, frame)
		}
	}
	if len(frames) == 0 {
		return nil
	}
	// Callers come first.
	slices.Reverse(frames)
	return &sentry.Stacktrace{Frames: frames}
}

// crashFrame is the frame of a function's line in a goroutine's stack, such
// as "github.com/duxet/netmon/api.(*server).flows(0xc000123456, ...)", or
// "created by main.main in goroutine 1" for the goroutine's start.
func crashFrame(line string) sentry.Frame {
	function := strings.TrimPrefix(line, "created by ")
	if before, _, ok := strings.Cut(function, " in goroutine "); ok {
		function = before
	}
	if open := strings.LastIndex(function, "("); open > 0 && strings.HasSuffix(function, ")") {
		function = function[:open]
	}

	// The package is the path up to the first dot after the last slash.
	var pkg string
	slash := max(strings.LastIndex(function, "/"), 0)
	if dot := strings.Index(function[slash:], "."); dot >= 0 {
		pkg, function = function[:slash+dot], function[slash+dot+1:]
	}
	return sentry.Frame{Module: pkg, Function: function, InApp: inApp(pkg)}
}

// runtimeFrame reports whether frame is a call in the Go runtime, which is
// how a goroutine crashed rather than where: panic's own, or one in the
// runtime's packages.
func runtimeFrame(frame sentry.Frame) bool {
	path := frame.Module
	if path == "" {
		return frame.Function == "panic"
	}
	return path == "runtime" || strings.HasPrefix(path, "internal/runtime/") || strings.HasPrefix(path, "runtime/internal/")
}

// setLocation sets the file and line of frame from a line such as
// "\tgithub.com/duxet/netmon/api/flows.go:42 +0x1d".
func setLocation(frame *sentry.Frame, line string) {
	location := strings.TrimSpace(line)
	if offset := strings.LastIndex(location, " +0x"); offset >= 0 {
		location = location[:offset]
	}
	if colon := strings.LastIndex(location, ":"); colon >= 0 {
		if n, err := strconv.Atoi(location[colon+1:]); err == nil {
			frame.Lineno = n
			location = location[:colon]
		}
	}
	if strings.HasPrefix(location, "/") {
		frame.AbsPath = location
	} else {
		frame.Filename = location
	}
}
