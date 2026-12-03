// The parts of Sentry's browser SDK that error-reports uses, in a chunk of
// their own that it loads only when netmon has an error tracker. Importing
// the SDK's whole namespace would take its session replay along.
export { captureException, init, withScope } from "@sentry/browser"
