import type * as React from "react"

import { cn } from "@/lib/utils"

/**
 * Holds a table in a card's content: it runs to the card's edges, with the
 * first and last columns in line with the card's title.
 */
export function CardTable({ className, ...props }: React.ComponentProps<"div">) {
  return (
    <div
      className={cn(
        "-mx-(--card-spacing) border-y last:-mb-(--card-spacing) last:border-b-0",
        "[&_thead]:bg-muted/50 [&_:is(th,td):first-child]:pl-(--card-spacing) [&_:is(th,td):last-child]:pr-(--card-spacing)",
        className
      )}
      {...props}
    />
  )
}
