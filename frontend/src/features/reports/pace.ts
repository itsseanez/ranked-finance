/**
 * What the Spending section's running-total chart, its table, and the line above it show, from the
 * server's `spending.pace`. Every amount shown is the server's string; numbers are only for
 * drawing. Nothing here adds money.
 */
import type { Report } from "@/features/reports/api";
import { dateTicks } from "@/features/reports/date-ticks";
import { text } from "@/features/reports/text";
import { formatMoney, formatShortDate, formatShortMonth } from "@/lib/money";

export type Pace = NonNullable<NonNullable<Report["spending"]>["pace"]>;

export type PaceRow = {
  position: number;
  /** For drawing only; undefined leaves a gap (after today, or past a period's end). */
  current?: number;
  previous?: number;
  currentShown?: string;
  previousShown?: string;
  /** The current period's day or month at this position, if it has one. */
  dateLabel?: string;
  previousDateLabel?: string;
};

const localDate = (iso: string) => {
  const [year, month, day = 1] = iso.split("-").map(Number);
  return new Date(year, month - 1, day);
};

const monthName = new Intl.DateTimeFormat(undefined, { month: "long" });

/** "Dec 12" for a day, "Jan 2026" for a month. */
function label(value: string | undefined, granularity: string | undefined) {
  if (!value) return undefined;
  return granularity === "month"
    ? formatShortMonth(value)
    : formatShortDate(value);
}

const monthAndYear = new Intl.DateTimeFormat(undefined, {
  month: "long",
  year: "numeric",
});
const yearName = new Intl.DateTimeFormat(undefined, { year: "numeric" });
const shortMonthName = new Intl.DateTimeFormat(undefined, { month: "short" });

/**
 * This period's and the previous period's names, for the legend and the table: the months
 * ("October", "September"; with years when they differ), quarters ("Q3 2026"), or years ("2025")
 * they are, whether current or past. The last 12 months and custom ranges keep their wording.
 */
export function paceNames(pace: Pace): [string, string] {
  const current = localDate(pace.through ?? "1970-01-01");
  const previous = localDate(pace.previousFrom ?? "1970-01-01");
  const quarter = (d: Date) =>
    text.spending.pace.quarterName(
      Math.floor(d.getMonth() / 3) + 1,
      yearName.format(d),
    );
  switch (pace.period) {
    case "month": {
      const format =
        current.getFullYear() === previous.getFullYear()
          ? monthName
          : monthAndYear;
      return [format.format(current), format.format(previous)];
    }
    case "quarter":
      return [quarter(current), quarter(previous)];
    case "year":
      return [yearName.format(current), yearName.format(previous)];
    default:
      return (
        text.spending.pace.names[pace.period ?? ""] ??
        text.spending.pace.names.custom
      );
  }
}

/**
 * Where the chart's axis is labeled, by position, and how: a daily chart on calendar days
 * (`dateTicks`: weekly for a month, the 1st and 15th for a quarter) of the current period, a
 * monthly chart on every month ("Jan").
 */
export function paceAxis(pace: Pace): {
  ticks: number[];
  label: (position: number) => string;
} {
  const dated = (pace.points ?? []).filter(
    (p): p is typeof p & { date: string } => p.date != null,
  );
  const dateAt = new Map(dated.map((p) => [p.position ?? 0, p.date]));
  if (pace.granularity === "month")
    return {
      ticks: dated.map((p) => p.position ?? 0),
      label: (position) => {
        const date = dateAt.get(position);
        return date ? shortMonthName.format(localDate(date)) : "";
      },
    };
  const wanted = new Set(dateTicks(dated.map((p) => p.date)).ticks);
  return {
    ticks: dated.filter((p) => wanted.has(p.date)).map((p) => p.position ?? 0),
    label: (position) => {
      const date = dateAt.get(position);
      return date ? formatShortDate(date) : "";
    },
  };
}

export function paceRows(pace: Pace, currency: string): PaceRow[] {
  const money = (v: string | undefined) =>
    v == null ? undefined : formatMoney(v, currency);
  return (pace.points ?? []).map((p) => {
    const dateLabel = label(p.date, pace.granularity);
    const previousDateLabel = label(p.previousDate, pace.granularity);
    return {
      position: p.position ?? 0,
      current: p.current == null ? undefined : Number(p.current),
      previous: p.previous == null ? undefined : Number(p.previous),
      currentShown: money(p.current),
      previousShown: money(p.previous),
      dateLabel,
      previousDateLabel,
    };
  });
}

/** What the previous period is called: "November", "Q3", "2025", "the 30 days before". */
function previousName(pace: Pace): string {
  const than = text.spending.pace.than;
  const from = localDate(pace.previousFrom ?? "1970-01-01");
  switch (pace.period) {
    case "month":
      return than.month(monthName.format(from));
    case "quarter":
      return than.quarter(Math.floor(from.getMonth() / 3) + 1);
    case "year":
      return than.year(from.getFullYear());
    case "last_12_months":
      return than.last_12_months();
    default:
      return than.custom(pace.previousDays ?? 0);
  }
}

/** "$1,240 by Dec 12, $180 less than November by then", from the server's numbers. */
export function paceSummary(pace: Pace, currency: string): string {
  const t = text.spending.pace;
  const total = formatMoney(pace.currentToDate ?? "0", currency);
  const through = pace.through ?? "";
  const by =
    pace.granularity === "month"
      ? monthName.format(localDate(through))
      : formatShortDate(through);
  const difference = pace.difference;
  if (difference == null || pace.previousAtSamePoint == null)
    return t.summary(total, by);
  const than = previousName(pace);
  if (Number(difference) === 0) return t.same(total, by, than);
  // The server's difference, without its sign: the words say which way.
  const amount = formatMoney(difference.replace(/^-/, ""), currency);
  return difference.startsWith("-")
    ? t.less(total, by, amount, than)
    : t.more(total, by, amount, than);
}
