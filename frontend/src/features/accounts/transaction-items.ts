import type {
  AccountTransactionPage,
  MonthFlow,
} from "@/features/accounts/api";
import type { TransactionRow } from "@/lib/categories";

/** One line of the virtualized list: a month heading, or a transaction under it. */
export type TransactionItem =
  | { type: "month"; month: string; flow: MonthFlow | undefined }
  | { type: "row"; row: TransactionRow; lastInMonth: boolean };

/**
 * Flattens the loaded pages into one list with a heading before each month. A month that spans
 * two pages gets one heading; its flow comes from whichever page has it (the server sends the same
 * whole-month totals on both).
 */
export function transactionItems(
  pages: AccountTransactionPage[],
): TransactionItem[] {
  const flows = new Map<string, MonthFlow>();
  for (const page of pages) {
    for (const flow of page.months ?? []) {
      if (flow.month) flows.set(flow.month, flow);
    }
  }
  const items: TransactionItem[] = [];
  let current: string | null = null;
  for (const page of pages) {
    for (const row of page.items ?? []) {
      const month = (row.date ?? "").slice(0, 7);
      if (month !== current) {
        const previous = items.at(-1);
        if (previous?.type === "row") previous.lastInMonth = true;
        items.push({ type: "month", month, flow: flows.get(month) });
        current = month;
      }
      items.push({ type: "row", row, lastInMonth: false });
    }
  }
  const last = items.at(-1);
  if (last?.type === "row") last.lastInMonth = true;
  return items;
}
