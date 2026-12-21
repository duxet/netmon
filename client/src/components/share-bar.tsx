import type * as React from "react"

import { TrafficBar } from "@/components/charts/traffic-bar"
import { formatPercent } from "@/lib/format"
import { cn } from "@/lib/utils"

/** A thin meter showing one value's share of a maximum, with its percentage. */
export function ShareBar({
  value,
  max,
  parts,
  label,
  className,
  barClassName,
}: {
  value: number
  max: number
  /** What the value is made of, to split the bar into. */
  parts?: { download: number; upload: number }
  /** Printed beside the bar instead of the percentage. */
  label?: React.ReactNode
  className?: string
  barClassName?: string
}) {
  const ratio = max > 0 ? Math.min(1, value / max) : 0
  return (
    <div className={cn("flex items-center justify-end gap-3", className)}>
      {parts ? (
        <TrafficBar {...parts} max={max} className={cn("h-1.5 min-w-12 flex-1", barClassName)} />
      ) : (
        <div className={cn("h-1.5 min-w-12 flex-1", barClassName)}>
          <div className="h-full rounded-r-[3px] bg-chart-total" style={{ width: `${ratio * 100}%` }} />
        </div>
      )}
      <span
        className={cn(
          "text-right tabular-nums",
          label === undefined ? "w-12 text-xs text-muted-foreground" : "min-w-16 font-medium"
        )}
      >
        {label ?? formatPercent(ratio)}
      </span>
    </div>
  )
}
