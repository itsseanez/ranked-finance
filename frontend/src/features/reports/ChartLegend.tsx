import type { LegendItem } from "@/features/reports/chart-style";

/** A chart's key: each series' swatch (a block, or a line for a line series) beside its name. */
export function ChartLegend({ items }: { items: LegendItem[] }) {
  return (
    <ul className="flex flex-wrap gap-x-5 gap-y-1.5 text-sm text-ink/70">
      {items.map((item) => (
        <li key={item.label} className="flex items-center gap-2">
          {item.dashed ? (
            <span
              aria-hidden
              className="w-4 border-t-2 border-dashed"
              style={{ borderColor: item.color, opacity: item.opacity }}
            />
          ) : (
            <span
              aria-hidden
              className={
                item.line ? "h-0.5 w-4 rounded-full" : "size-3 rounded"
              }
              style={{ background: item.color, opacity: item.opacity }}
            />
          )}
          {item.label}
        </li>
      ))}
    </ul>
  );
}
