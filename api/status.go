package api

import (
	"time"

	"github.com/duxet/netmon/collector"
	"github.com/duxet/netmon/version"
	"github.com/gofiber/fiber/v3"
)

// staleRecording is how long after the last round of recording the
// collector counts as stuck, as rounds come every minute.
const staleRecording = 3 * time.Minute

// registerStatusRoutes adds the endpoint that tells how netmon is doing,
// with health telling how its collector is, if it has one, and errorTracking
// whether it sends errors to an error tracker.
func registerStatusRoutes(app *fiber.App, health *collector.Health, errorTracking bool) {
	app.Get("/api/status", func(c fiber.Ctx) error {
		dto := StatusDTO{Version: version.String(), ErrorTracking: errorTracking}
		if health != nil {
			dto.Collector = newCollectorStatusDTO(health.Status(), time.Now())
		}
		return c.JSON(dto)
	})
}

func newCollectorStatusDTO(status collector.HealthStatus, now time.Time) *CollectorStatusDTO {
	dto := &CollectorStatusDTO{
		Running:  status.Running,
		Error:    nonEmpty(status.Error),
		Warnings: status.Warnings,
	}
	if dto.Warnings == nil {
		dto.Warnings = []string{}
	}
	// Rounds come every minute, even without traffic, so a collector that
	// started a while ago and hasn't recorded since is stuck too.
	since := status.StartedAt
	if !status.LastRecorded.IsZero() {
		at := status.LastRecorded
		dto.LastRecorded = &at
		since = at
	}
	dto.Stale = status.Running && !since.IsZero() && now.Sub(since) > staleRecording
	return dto
}
