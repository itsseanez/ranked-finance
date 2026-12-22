import type { ReactNode } from "react";
import { text } from "@/features/reports/text";

export type Cell = { value: ReactNode; numeric?: boolean };

/** A number or name in a table or chart that opens its transactions. */
export const drillButton =
  "cursor-pointer rounded text-left decoration-ink/40 underline-offset-4 hover:underline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent";

/** A plain data table; it scrolls sideways inside its card, never the page. */
export function DataTable({
  caption,
  head,
  rows,
}: {
  caption: string;
  head: Cell[];
  rows: Cell[][];
}) {
  if (rows.length === 0)
    return <p className="text-sm text-ink/70">{text.section.empty}</p>;
  const align = (c: Cell) =>
    c.numeric ? "text-right tabular-nums" : "text-left";
  return (
    <div className="overflow-x-auto">
      <table className="w-full border-collapse text-sm">
        <caption className="sr-only">{caption}</caption>
        <thead>
          <tr className="border-b border-line text-ink/70">
            {head.map((c, i) => (
              <th
                key={i}
                scope="col"
                className={`px-2 py-2 font-medium whitespace-nowrap first:pl-0 last:pr-0 ${align(c)}`}
              >
                {c.value}
              </th>
            ))}
          </tr>
        </thead>
        <tbody>
          {rows.map((row, r) => (
            <tr key={r} className="border-b border-line last:border-0">
              {row.map((c, i) =>
                i === 0 ? (
                  <th
                    key={i}
                    scope="row"
                    className={`py-2 pr-2 font-normal whitespace-nowrap ${align(c)}`}
                  >
                    {c.value}
                  </th>
                ) : (
                  <td
                    key={i}
                    className={`px-2 py-2 whitespace-nowrap last:pr-0 ${align(c)}`}
                  >
                    {c.value}
                  </td>
                ),
              )}
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}
