import { DIRECTION_CONFIG } from "@/components/charts/config"
import { cn } from "@/lib/utils"

/** Which color is download and which is upload, in every chart that has both. */
export function DirectionLegend({ className }: { className?: string }) {
  return (
    <div className={cn("flex items-center gap-3 text-xs text-muted-foreground", className)}>
      {Object.values(DIRECTION_CONFIG).map(({ label, color }) => (
        <span key={label} className="flex items-center gap-1.5">
          <span aria-hidden className="size-2 rounded-[2px]" style={{ backgroundColor: color }} />
          {label}
        </span>
      ))}
    </div>
  )
}
