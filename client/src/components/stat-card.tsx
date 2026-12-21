import { MinusIcon, TrendingDownIcon, TrendingUpIcon } from "lucide-react"
import * as React from "react"

import { Card } from "@/components/ui/card"
import { Skeleton } from "@/components/ui/skeleton"
import { formatDelta } from "@/lib/format"
import { cn } from "@/lib/utils"

/** The columns of a group as wide as the page, by how many figures it has. */
const COLUMNS: Record<number, string> = {
  3: "@2xl/stats:grid-cols-3",
  4: "@3xl/stats:grid-cols-4",
}

/** A page's headline figures: StatCards side by side on one card. */
export function StatGroup({ children }: { children: React.ReactNode }) {
  return (
    <Card className="@container/stats gap-0 py-0">
      {/* The gaps let the border's color through, as hairlines between the figures. */}
      <dl className={cn("grid grid-cols-2 gap-px bg-border", COLUMNS[React.Children.count(children)])}>{children}</dl>
    </Card>
  )
}

interface StatCardProps {
  label: string
  value: React.ReactNode
  icon?: React.ComponentType<{ className?: string }>
  /** Relative change vs. the previous period, e.g. 0.12 for +12%. */
  delta?: { ratio: number; period: string } | null
  footer?: React.ReactNode
  /** Small marker drawn before the label, tying the card to a chart series. */
  seriesColor?: string
  loading?: boolean
}

function Delta({ ratio, period }: { ratio: number; period: string }) {
  // Traffic going up is neither good nor bad, so the change stays neutral and
  // carries direction with an icon.
  const Icon = ratio > 0.005 ? TrendingUpIcon : ratio < -0.005 ? TrendingDownIcon : MinusIcon
  return (
    <span
      className="inline-flex items-center gap-1 text-xs font-medium text-muted-foreground tabular-nums"
      title={`Compared with the previous ${period}`}
    >
      <Icon aria-hidden className="size-3.5" />
      {formatDelta(ratio)}
      <span className="sr-only">compared with the previous {period}</span>
    </span>
  )
}

/** An amount with its unit set smaller: "165.1 GB". */
function Amount({ children }: { children: string }) {
  const space = children.indexOf(" ")
  if (space < 0) return children
  return (
    <>
      {children.slice(0, space)}
      <span className="text-[0.6em]/none font-medium text-muted-foreground">{children.slice(space)}</span>
    </>
  )
}

/** One headline figure, in a StatGroup. */
export function StatCard({ label, value, icon: Icon, delta, footer, seriesColor, loading }: StatCardProps) {
  return (
    // An odd one out takes the whole row, until all fit in one.
    <div className="flex min-w-0 flex-col gap-1 bg-card p-4 last:odd:col-span-full @2xl/stats:last:odd:col-span-1">
      <dt className="flex items-center gap-1.5 text-sm text-muted-foreground">
        {seriesColor && (
          <span aria-hidden className="size-2 shrink-0 rounded-[2px]" style={{ backgroundColor: seriesColor }} />
        )}
        {Icon && !seriesColor && <Icon className="size-3.5" />}
        {label}
      </dt>
      <dd className="flex flex-wrap items-baseline gap-x-2.5">
        <div className="font-heading text-2xl font-semibold tracking-tight @3xl/stats:text-[1.75rem]/9">
          {loading ? (
            <Skeleton className="my-1 h-7 w-28" />
          ) : typeof value === "string" ? (
            <Amount>{value}</Amount>
          ) : (
            value
          )}
        </div>
        {delta && !loading && <Delta {...delta} />}
      </dd>
      {footer !== undefined && (
        <dd className={cn("min-w-0 text-xs text-muted-foreground", loading && "invisible")}>{footer}</dd>
      )}
    </div>
  )
}
