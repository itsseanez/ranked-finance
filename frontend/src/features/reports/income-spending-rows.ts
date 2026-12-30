import type { Report } from "@/features/reports/api";
import { formatYear } from "@/features/reports/period";
import { text } from "@/features/reports/text";
import {
  formatMoney,
  formatMonth,
  formatShortDate,
  formatShortDateRange,
} from "@/lib/money";

/** One day, week, month, or year of income and spending, as the server sums it. */
export type Bucket = NonNullable<
  NonNullable<Report["incomeSpending"]>["buckets"]
>[number];

/** Days and weeks get a running "Saved so far"; months and years a savings rate each. */
export const isRunning = (unit: string) => unit === "day" || unit === "week";

/** "Dec 8", "Oct 5 – 11", "December 2026", or "2026": a bucket's name in the user's locale. */
export function bucketLabel(
  { start = "", end = "" }: Pick<Bucket, "start" | "end">,
  unit: string,
): string {
  if (unit === "day") return formatShortDate(start);
  if (unit === "week") return formatShortDateRange(start, end);
  if (unit === "year") return formatYear(start.slice(0, 4));
  return formatMonth(start.slice(0, 7));
}

export type Row = {
  start: string;
  label: string;
  /** For drawing only; every amount shown is the server's string. Null in a bucket to come. */
  income: number | null;
  spending: number | null;
  savedSoFar: number | null;
  rate: number | null;
  /** 0 where the bucket has no rate, so its "—" sits on the 0% line; null elsewhere. */
  noRate: number | null;
  shown: {
    income: string;
    spending: string;
    saved: string;
    savedSoFar: string;
    rate: string;
  };
};

const drawn = (amount: string | undefined | null) =>
  amount == null ? null : Number(amount);

/** The chart's and the table's rows, one per bucket. */
export function incomeSpendingRows(
  buckets: Bucket[],
  unit: string,
  currency: string,
): Row[] {
  const money = (amount: string | undefined | null) =>
    formatMoney(amount ?? "0", currency);
  return buckets.map((b) => ({
    start: b.start ?? "",
    label: bucketLabel(b, unit),
    income: drawn(b.income),
    spending: drawn(b.spending),
    savedSoFar: drawn(b.savedSoFar),
    rate: b.savingsRate ?? null,
    noRate: b.savingsRate == null ? 0 : null,
    shown: {
      income: money(b.income),
      spending: money(b.spending),
      saved: money(b.saved),
      savedSoFar: money(b.savedSoFar),
      rate:
        b.savingsRate == null
          ? text.incomeSpending.noRate
          : text.percent(b.savingsRate),
    },
  }));
}

/** True while only one bucket has amounts (the 1st of a month): a line through one point is invisible. */
export const savedSoFarNeedsDot = (rows: Row[]) =>
  rows.filter((row) => row.savedSoFar !== null).length === 1;
