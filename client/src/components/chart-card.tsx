import { Link, type LinkProps } from "@tanstack/react-router"
import { ChartColumnIcon, ChevronRightIcon, TableIcon } from "lucide-react"
import * as React from "react"

import { CardTable } from "@/components/card-table"
import { DirectionLegend } from "@/components/charts/legend"
import {
  Card,
  CardAction,
  CardContent,
  CardDescription,
  CardHeader,
  CardTitle,
} from "@/components/ui/card"
import { Button } from "@/components/ui/button"
import { Tooltip, TooltipContent, TooltipTrigger } from "@/components/ui/tooltip"
import { cn } from "@/lib/utils"

interface ChartCardProps {
  title: React.ReactNode
  description?: React.ReactNode
  /** The chart's accessible twin: the same values as a table. */
  table?: React.ReactNode
  children: React.ReactNode
  className?: string
  contentClassName?: string
  /** The widget's own page, with the full list of results. */
  to?: LinkProps["to"]
  /** Whether the chart tells download and upload apart, which the legend explains. */
  legend?: boolean
}

/** A card holding a chart, with a toggle to read the same data as a table. */
export function ChartCard({
  title,
  description,
  table,
  children,
  className,
  contentClassName,
  to,
  legend = false,
}: ChartCardProps) {
  const [showTable, setShowTable] = React.useState(false)
  const asTable = showTable && Boolean(table)
  const toggleLabel = asTable ? "Show as a chart" : "Show as a table"

  return (
    <Card className={className}>
      <CardHeader>
        <CardTitle>
          {to ? (
            <Link
              to={to}
              className="group/title inline-flex items-center gap-0.5 rounded-sm outline-none focus-visible:ring-3 focus-visible:ring-ring/50"
            >
              {title}
              <ChevronRightIcon
                aria-hidden
                className="size-4 text-muted-foreground transition-transform group-hover/title:translate-x-0.5 group-hover/title:text-foreground"
              />
            </Link>
          ) : (
            title
          )}
        </CardTitle>
        {(description || (legend && !asTable)) && (
          <div className="flex flex-col gap-1.5">
            {description && <CardDescription>{description}</CardDescription>}
            {/* Where the title leaves no room beside it, the legend goes under it. */}
            {legend && !asTable && <DirectionLegend className="@md/card-header:hidden" />}
          </div>
        )}
        {(table || legend) && (
          <CardAction className="-mt-1 -mb-1 flex h-7 items-center gap-3">
            {legend && !asTable && <DirectionLegend className="hidden @md/card-header:flex" />}
            {table && (
              <Tooltip>
                <TooltipTrigger asChild>
                  <Button
                    variant="ghost"
                    size="icon-sm"
                    className="-mr-1.5 text-muted-foreground hover:text-foreground"
                    aria-label={toggleLabel}
                    onClick={() => setShowTable(!asTable)}
                  >
                    {asTable ? <ChartColumnIcon /> : <TableIcon />}
                  </Button>
                </TooltipTrigger>
                <TooltipContent>{toggleLabel}</TooltipContent>
              </Tooltip>
            )}
          </CardAction>
        )}
      </CardHeader>
      <CardContent className={cn("flex-1", contentClassName)}>
        {asTable ? <CardTable className="max-h-96 overflow-auto">{table}</CardTable> : children}
      </CardContent>
    </Card>
  )
}
