import { Link, type LinkProps } from "@tanstack/react-router"
import * as React from "react"

import { DIRECTION_CONFIG } from "@/components/charts/config"
import { TrafficBar } from "@/components/charts/traffic-bar"
import { Table, TableBody, TableCell, TableHead, TableHeader, TableRow } from "@/components/ui/table"
import { Tooltip, TooltipContent, TooltipTrigger } from "@/components/ui/tooltip"
import { formatBytes } from "@/lib/format"
import { cn } from "@/lib/utils"

export interface RankedRow {
  key: string
  label: string
  download: number
  upload: number
  total: number
  /** A picture before the label, such as the kind of device. */
  icon?: React.ReactNode
}

// The label and value sit above the bar, or on both sides of it where there is room.
const ROW_CLASS =
  "grid w-full grid-cols-[minmax(0,1fr)_auto] items-center gap-x-3 gap-y-1 rounded-md px-2 py-1.5 text-left text-sm @md/ranked:h-9 @md/ranked:grid-cols-[minmax(0,11rem)_minmax(0,1fr)_4.5rem] @md/ranked:py-0 @3xl/ranked:grid-cols-[minmax(0,18rem)_minmax(0,1fr)_4.5rem]"
const INTERACTIVE_CLASS =
  "cursor-pointer outline-none transition-colors hover:bg-muted focus-visible:ring-3 focus-visible:ring-ring/50"

function RowContent({ row, max }: { row: RankedRow; max: number }) {
  return (
    <>
      <span className="flex min-w-0 items-center gap-2">
        {row.icon}
        <span className="truncate">{row.label}</span>
      </span>
      <span className="text-right font-medium whitespace-nowrap tabular-nums @md/ranked:order-last">
        {formatBytes(row.total)}
      </span>
      <TrafficBar
        download={row.download}
        upload={row.upload}
        max={max}
        className="col-span-2 @md/ranked:col-span-1"
      />
    </>
  )
}

function RowTooltip({ row }: { row: RankedRow }) {
  return (
    // Looks like the tooltips of the other charts, which have no arrow.
    <TooltipContent
      sideOffset={4}
      className="flex-col items-stretch gap-1.5 rounded-lg border bg-popover px-2.5 text-popover-foreground shadow-xl [&_svg]:hidden!"
    >
      <span className="font-medium break-all">{row.label}</span>
      {(["download", "upload"] as const).map((direction) => (
        <span key={direction} className="flex items-center gap-1.5 tabular-nums">
          <span
            aria-hidden
            className="size-2 rounded-[2px]"
            style={{ backgroundColor: DIRECTION_CONFIG[direction].color }}
          />
          {DIRECTION_CONFIG[direction].label}
          <span className="ml-auto pl-4 font-medium">{formatBytes(row[direction])}</span>
        </span>
      ))}
    </TooltipContent>
  )
}

/**
 * Horizontal bars ranked by total traffic, split into download and upload,
 * with the totals printed beside them. Rows that lead somewhere are links, or
 * buttons with onSelect.
 */
export function RankedBarChart({
  rows,
  linkFor,
  onSelect,
}: {
  rows: RankedRow[]
  /** Where a row leads; undefined for rows that lead nowhere, such as "Other". */
  linkFor?: (row: RankedRow) => LinkProps | undefined
  onSelect?: (row: RankedRow) => void
}) {
  const max = Math.max(0, ...rows.map((row) => row.total))

  return (
    <div className="@container/ranked">
      <ul className="-mx-2 flex flex-col">
        {rows.map((row) => {
          const link = linkFor?.(row)
          const content = <RowContent row={row} max={max} />
          return (
            <li key={row.key}>
              <Tooltip>
                <TooltipTrigger asChild>
                  {link ? (
                    <Link {...link} className={cn(ROW_CLASS, INTERACTIVE_CLASS)}>
                      {content}
                    </Link>
                  ) : onSelect ? (
                    <button type="button" className={cn(ROW_CLASS, INTERACTIVE_CLASS)} onClick={() => onSelect(row)}>
                      {content}
                    </button>
                  ) : (
                    <div className={ROW_CLASS}>{content}</div>
                  )}
                </TooltipTrigger>
                <RowTooltip row={row} />
              </Tooltip>
            </li>
          )
        })}
      </ul>
    </div>
  )
}

export function RankedTable({ rows, labelHeader }: { rows: RankedRow[]; labelHeader: string }) {
  return (
    <Table>
      <TableHeader>
        <TableRow>
          <TableHead>{labelHeader}</TableHead>
          <TableHead className="text-right">Download</TableHead>
          <TableHead className="text-right">Upload</TableHead>
          <TableHead className="text-right">Total</TableHead>
        </TableRow>
      </TableHeader>
      <TableBody>
        {rows.map((row) => (
          <TableRow key={row.key}>
            <TableCell className="max-w-48 truncate">{row.label}</TableCell>
            <TableCell className="text-right tabular-nums">{formatBytes(row.download)}</TableCell>
            <TableCell className="text-right tabular-nums">{formatBytes(row.upload)}</TableCell>
            <TableCell className="text-right font-medium tabular-nums">
              {formatBytes(row.total)}
            </TableCell>
          </TableRow>
        ))}
      </TableBody>
    </Table>
  )
}
