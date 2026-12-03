package api

import (
	"errors"
	"log/slog"

	"github.com/duxet/netmon/errortracking"
	"github.com/gofiber/fiber/v3"
)

// registerErrorTrackingRoutes adds the endpoint the web UI's Sentry SDK sends
// its errors to, as its tunnel, which passes them on to the error tracker
// netmon sends its own to. That way the browser needn't reach the tracker,
// nor know its DSN. Without a tracker, there is no endpoint.
func registerErrorTrackingRoutes(app *fiber.App, tracker *errortracking.Tracker) {
	if tracker == nil {
		return
	}

	app.Post("/api/errors", func(c fiber.Ctx) error {
		if len(c.Body()) > errortracking.MaxEnvelope {
			return fiber.NewError(fiber.StatusRequestEntityTooLarge, "errors are sent a few at a time")
		}
		answer, err := tracker.Forward(c.Context(), c.Body())
		if errors.Is(err, errortracking.ErrInvalidEnvelope) {
			return badRequest(err.Error())
		}
		if err != nil {
			// Logged as a warning, as an error would go to the tracker too.
			slog.Warn("Can't pass the web UI's errors on to the error tracker", "err", err)
			return fiber.NewError(fiber.StatusBadGateway, "the error tracker can't be reached")
		}
		for name := range answer.Header {
			c.Set(name, answer.Header.Get(name))
		}
		return c.Status(answer.Status).Send(answer.Body)
	})
}
