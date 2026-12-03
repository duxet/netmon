package errortracking

import (
	"reflect"
	"strings"
	"testing"
	"time"

	"github.com/getsentry/sentry-go"
)

// output is what a release build, with -trimpath, writes when a handler
// crashes.
const output = `panic: runtime error: invalid memory address or nil pointer dereference
[signal SIGSEGV: segmentation violation code=0x1 addr=0x0 pc=0x6b1c2a]

goroutine 87 [running]:
github.com/duxet/netmon/api.(*flowSearch).matches(0x0, {0xc0004a2000, ...})
	github.com/duxet/netmon/api/search.go:61 +0x2a
github.com/duxet/netmon/api.pageFlows(...)
	github.com/duxet/netmon/api/flows.go:212
github.com/gofiber/fiber/v3.(*App).next(0xc000208008, 0xc0002c6000)
	github.com/gofiber/fiber/v3@v3.7.0/router.go:204 +0x1c4
created by github.com/valyala/fasthttp.(*workerPool).getCh in goroutine 12
	github.com/valyala/fasthttp@v1.80.0/workerpool.go:197 +0x10e

goroutine 1 [IO wait]:
main.main()
	github.com/duxet/netmon/main.go:400 +0x88
`

func TestCrashEvent(t *testing.T) {
	at := time.Date(2026, 12, 3, 10, 0, 0, 0, time.UTC)
	event := crashEvent(output, at)
	if event.Level != sentry.LevelFatal || !event.Timestamp.Equal(at) {
		t.Errorf("event is %s at %s, want fatal at %s", event.Level, event.Timestamp, at)
	}
	exception := event.Exception[0]
	if exception.Type != "panic" || exception.Value != "runtime error: invalid memory address or nil pointer dereference" {
		t.Errorf("exception is %q: %q, want the panic", exception.Type, exception.Value)
	}

	want := []sentry.Frame{
		{Module: "github.com/valyala/fasthttp", Function: "(*workerPool).getCh", Filename: "github.com/valyala/fasthttp@v1.80.0/workerpool.go", Lineno: 197},
		{Module: "github.com/gofiber/fiber/v3", Function: "(*App).next", Filename: "github.com/gofiber/fiber/v3@v3.7.0/router.go", Lineno: 204},
		{Module: "github.com/duxet/netmon/api", Function: "pageFlows", Filename: "github.com/duxet/netmon/api/flows.go", Lineno: 212, InApp: true},
		{Module: "github.com/duxet/netmon/api", Function: "(*flowSearch).matches", Filename: "github.com/duxet/netmon/api/search.go", Lineno: 61, InApp: true},
	}
	frames := exception.Stacktrace.Frames
	if len(frames) != len(want) {
		t.Fatalf("stack has %d frames, want those of the goroutine that crashed: %+v", len(frames), frames)
	}
	for i := range want {
		if !reflect.DeepEqual(frames[i], want[i]) {
			t.Errorf("frame %d is %+v, want %+v", i, frames[i], want[i])
		}
	}
}

func TestCrashEventOfFatalError(t *testing.T) {
	event := crashEvent("fatal error: concurrent map writes\n\ngoroutine 7 [running]:\ninternal/runtime/maps.fatal({0x8a3c1b?, 0x0?})\n\t/usr/local/go/src/runtime/panic.go:1046 +0x18\nmain.main.func1()\n\t/src/main.go:8 +0x48\n", time.Now())
	exception := event.Exception[0]
	if exception.Type != "fatal error" || exception.Value != "concurrent map writes" {
		t.Errorf("exception is %q: %q, want the fatal error", exception.Type, exception.Value)
	}
	if frames := exception.Stacktrace.Frames; len(frames) != 1 || frames[0].Function != "main.func1" || frames[0].AbsPath != "/src/main.go" {
		t.Errorf("stack is %+v, want main.main.func1 alone, without the runtime", frames)
	}

	// Output that isn't a panic or a fatal error is named by its first line.
	event = crashEvent("SIGSEGV: segmentation violation\nPC=0x7f3c m=5 sigcode=1\nsignal arrived during cgo execution\n", time.Now())
	if exception := event.Exception[0]; exception.Type != "SIGSEGV: segmentation violation" || exception.Stacktrace != nil {
		t.Errorf("exception is %q with %v, want the first line, without a stack", exception.Type, exception.Stacktrace)
	}
}

func TestCrashOutputIsBounded(t *testing.T) {
	event := crashEvent("panic: boom\n"+strings.Repeat("x", 2*maxCrashOutput), time.Now())
	if got := event.Contexts["crash"]["output"].(string); len(got) > maxCrashOutput+10 {
		t.Errorf("crash output is %d bytes, want at most about %d", len(got), maxCrashOutput)
	}
}
