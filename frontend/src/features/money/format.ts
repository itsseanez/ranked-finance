import { formatMoney } from "@/lib/money";
import type { TransactionRow } from "@/features/money/api";

/** "2026-11-28" as a local date (new Date("2026-11-28") would be UTC midnight). */
function localDate(isoDate: string): Date {
  const [year, month, day] = isoDate.split("-").map(Number);
  return new Date(year, month - 1, day);
}

export const formatDate = (isoDate: string) =>
  new Intl.DateTimeFormat(undefined, { dateStyle: "medium" }).format(
    localDate(isoDate),
  );

/** Spending shows a minus sign, so direction never depends on color. The API has no currency yet. */
export const formatAmount = (row: TransactionRow) =>
  formatMoney(row.amount ?? "0", "USD");

export const isMoneyOut = (row: TransactionRow) => Number(row.amount) < 0;
