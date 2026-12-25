/** One line in a chart's hover box: its swatch (a filled square, or a short line), name, amount. */
export type SwatchRow = {
  key: string;
  name: string;
  amount: string;
  color: string;
  /** Drawn as a line on the chart (a total), so its swatch is a line. */
  line?: boolean;
};

/**
 * A chart's hover box with each series' colour beside its name, matching the chart's legend. The
 * names stay, so colour is never the only signal. Drawn by Recharts' `Tooltip content`.
 */
export function SwatchTooltip({
  title,
  rows,
}: {
  title: string;
  rows: SwatchRow[];
}) {
  if (rows.length === 0) return null;
  return (
    <div className="rounded-xl border border-line bg-card px-3 py-2 text-[13px] text-ink shadow-sm">
      <p className="mb-1 font-semibold">{title}</p>
      <ul className="flex flex-col gap-1">
        {rows.map((row) => (
          <li key={row.key} className="flex items-center gap-2">
            <span
              aria-hidden
              className={
                row.line ? "h-0.5 w-3 rounded-full" : "size-2.5 rounded-sm"
              }
              style={{ background: row.color }}
            />
            <span className="flex-1">{row.name}</span>
            <span className="ml-4 tabular-nums">{row.amount}</span>
          </li>
        ))}
      </ul>
    </div>
  );
}
