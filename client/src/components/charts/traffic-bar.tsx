import { DIRECTION_CONFIG } from "@/components/charts/config"
import { cn } from "@/lib/utils"

/** A thin bar as long as its share of `max`, split into download and upload. */
export function TrafficBar({
  download,
  upload,
  max,
  className,
}: {
  download: number
  upload: number
  max: number
  className?: string
}) {
  const total = download + upload
  if (total <= 0 || max <= 0) return <div aria-hidden className={cn("h-2", className)} />

  return (
    <div aria-hidden className={cn("h-2", className)}>
      {/* The gap shows the surface between the two parts, so they don't touch. */}
      <div
        className="flex h-full min-w-1 gap-0.5 overflow-hidden rounded-r-[4px]"
        style={{ width: `${Math.min(1, total / max) * 100}%` }}
      >
        {([["download", download], ["upload", upload]] as const).map(
          ([direction, bytes]) =>
            // Less than half a percent wouldn't be a pixel wide, but would still cost the gap.
            bytes / total >= 0.005 && (
              <div
                key={direction}
                className="h-full min-w-0.5"
                style={{ flex: `${bytes / total} 1 0`, backgroundColor: DIRECTION_CONFIG[direction].color }}
              />
            )
        )}
      </div>
    </div>
  )
}
