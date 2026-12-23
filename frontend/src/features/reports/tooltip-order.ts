/** What Recharts hands a tooltip sorter for each entry: which series, and the hovered row. */
type Entry = { dataKey?: unknown; payload?: unknown };

const num = (row: unknown, key: unknown): number =>
  Number((row as Record<string, unknown> | undefined)?.[String(key)] ?? 0);

/**
 * A tooltip sorter for plain (unstacked) series on one axis: the highest plotted value first, as
 * the lines appear on the chart. Recharts sorts ascending by the number returned, so it is negated.
 * Order only: the amounts shown stay the server's strings.
 */
export const byPlottedValue = () => (entry: Entry) =>
  -num(entry.payload, entry.dataKey);

/**
 * A tooltip sorter for a stack split by sign plus a separate line: each entry sits where its band
 * (or the line) is at the hovered point, top to bottom. `stack` lists the bands in series order
 * (bottom-first, as drawn); positive bands pile up from zero, negative ones down from zero.
 * A band is placed by its middle, the line by its value.
 */
export function byStackedPosition(stack: string[], line: string) {
  return (entry: Entry) => {
    const row = entry.payload;
    if (entry.dataKey === line) return -num(row, line);
    let up = 0;
    let down = 0;
    for (const key of stack) {
      const v = num(row, key);
      const from = v >= 0 ? up : down;
      if (v >= 0) up += v;
      else down += v;
      if (key === entry.dataKey) return -(from + v / 2);
    }
    return 0;
  };
}
