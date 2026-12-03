import type { QueryClient } from "@tanstack/react-query"
import { isNotFound, isRedirect } from "@tanstack/react-router"

import { ApiError } from "@/lib/api"
import { statusQuery } from "@/lib/queries"

/**
 * Errors in the web UI go to the error tracker netmon sends its own errors to
 * (sentry_dsn), through netmon: the SDK sends them to /api/errors, and netmon
 * passes them on with its DSN. The SDK is only loaded when netmon has a
 * tracker, and errors from before it has loaded are kept until then.
 */

/**
 * The DSN the SDK is given, which it needs to start. Its errors go to netmon,
 * which sends them to the tracker's project under the tracker's DSN instead.
 */
const DSN = "https://netmon@netmon.invalid/1"

interface Report {
  error: unknown
  /** How the error was caught, as the SDK names it, and whether the page went on. */
  mechanism: string
  handled: boolean
  /** The components an error in rendering came from, as React tells them. */
  componentStack?: string
}

/** Errors from before the SDK loaded; null once it has, or isn't wanted. */
let pending: Report[] | null = []
let send: ((report: Report) => void) | null = null

/** Uncaught errors from before the SDK loaded, whose own handlers report them after. */
function keep(event: ErrorEvent | PromiseRejectionEvent) {
  pending?.push(
    event instanceof ErrorEvent
      ? { error: event.error ?? event.message, mechanism: "onerror", handled: false }
      : { error: event.reason, mechanism: "onunhandledrejection", handled: false }
  )
}
window.addEventListener("error", keep)
window.addEventListener("unhandledrejection", keep)

function stopKeeping() {
  window.removeEventListener("error", keep)
  window.removeEventListener("unhandledrejection", keep)
}

/**
 * Reports an error React caught while rendering: one that an error boundary,
 * such as a route's, showed instead of the page (handled), or one that took
 * the page down. The browser doesn't see these.
 */
export function reportRenderError(error: unknown, handled: boolean, componentStack?: string) {
  // The router throws these to show another page; they aren't errors.
  if (isNotFound(error) || isRedirect(error)) return
  const report = { error, mechanism: "react", handled, componentStack }
  if (send) send(report)
  else pending?.push(report)
}

/** Starts sending errors, when netmon has an error tracker to send them to. */
export async function startErrorReports(queryClient: QueryClient) {
  try {
    const status = await queryClient.fetchQuery(statusQuery())
    if (!status.ErrorTracking) throw new Error("netmon has no error tracker")

    const Sentry = await import("@/lib/sentry")
    Sentry.init({
      dsn: DSN,
      tunnel: "/api/errors",
      release: `netmon@${status.Version}`,
      // Errors alone: no sessions, nor reports of what the SDK dropped.
      integrations: (defaults) => defaults.filter((integration) => integration.name !== "BrowserSession"),
      sendClientReports: false,
      beforeSend(event, hint) {
        // The API's own errors are netmon's to report, and the page shows them.
        return hint.originalException instanceof ApiError ? null : event
      },
    })
    send = ({ error, mechanism, handled, componentStack }) => {
      Sentry.withScope((scope) => {
        if (componentStack) scope.setContext("react", { componentStack })
        Sentry.captureException(error, { mechanism: { type: mechanism, handled } })
      })
    }
  } catch {
    // Without a tracker, or when netmon can't say whether it has one, errors
    // go to the console alone.
  }

  stopKeeping()
  const reports = pending ?? []
  pending = null
  if (send) reports.forEach(send)
}
