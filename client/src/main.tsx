import "./index.css"

import { QueryClient, QueryClientProvider } from "@tanstack/react-query"
import { createRouter, RouterProvider } from "@tanstack/react-router"
import { StrictMode } from "react"
import { createRoot } from "react-dom/client"

import { ThemeProvider } from "@/components/theme-provider"
import { TooltipProvider } from "@/components/ui/tooltip"
import { reportRenderError, startErrorReports } from "@/lib/error-reports"
import { REFRESH_INTERVAL } from "@/lib/queries"
import { routeTree } from "./routeTree.gen"

const queryClient = new QueryClient({
  defaultOptions: {
    queries: {
      staleTime: 30_000,
      refetchInterval: REFRESH_INTERVAL,
      retry: 1,
    },
  },
})

const router = createRouter({
  routeTree,
  context: { queryClient },
  defaultPreload: "intent",
  // Preloaded data lives in the React Query cache, not the router's.
  defaultPreloadStaleTime: 0,
  scrollRestoration: true,
})

declare module "@tanstack/react-router" {
  interface Register {
    router: typeof router
  }
}

// React doesn't let errors in rendering reach the browser, so they are
// reported from here, and still logged as React logs them.
createRoot(document.getElementById("root")!, {
  onCaughtError: (error, info) => {
    console.error(error)
    reportRenderError(error, true, info.componentStack)
  },
  onUncaughtError: (error, info) => {
    console.error(error)
    reportRenderError(error, false, info.componentStack)
  },
}).render(
  <StrictMode>
    <ThemeProvider>
      <QueryClientProvider client={queryClient}>
        <TooltipProvider delayDuration={200}>
          <RouterProvider router={router} />
        </TooltipProvider>
      </QueryClientProvider>
    </ThemeProvider>
  </StrictMode>
)

void startErrorReports(queryClient)
