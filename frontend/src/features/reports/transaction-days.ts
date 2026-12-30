import type { ReportTransactionPage } from "@/features/reports/api";
import type { TransactionRow } from "@/lib/categories";

/** One line of the virtualized list: a day heading with its total, or a transaction under it. */
export type DayItem =
  | { type: "day"; date: string; total: string }
  | { type: "row"; row: TransactionRow; lastInGroup: boolean };

/**
 * Flattens the loaded pages into one list with a heading before each day. A day that spans two
 * pages gets one heading, using the whole-day total sent by the server on both pages.
 */
export function dayItems(pages: ReportTransactionPage[]): DayItem[] {
  const totals = new Map<string, string>();
  for (const page of pages) {
    for (const day of page.days ?? []) {
      if (day.date && day.total != null) totals.set(day.date, day.total);
    }
  }
  const items: DayItem[] = [];
  let current: string | null = null;
  for (const page of pages) {
    for (const row of page.items ?? []) {
      const date = row.date ?? "";
      if (date !== current) {
        const previous = items.at(-1);
        if (previous?.type === "row") previous.lastInGroup = true;
        items.push({ type: "day", date, total: totals.get(date) ?? "0.00" });
        current = date;
      }
      items.push({ type: "row", row, lastInGroup: false });
    }
  }
  const last = items.at(-1);
  if (last?.type === "row") last.lastInGroup = true;
  return items;
}
