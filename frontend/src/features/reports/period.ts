import { text } from "@/features/reports/text";
import { formatDate, formatMonth } from "@/lib/money";

/**
 * The dates a report covers. Today is the server's (the user's date in their time zone), never the
 * browser's, so it's passed in wherever it matters.
 */
export type PeriodUnit = "month" | "quarter" | "year";

export type Period =
  /** A whole calendar period. `at` is "2026-12", "2026-Q4", or "2026"; null is the current one. */
  | { kind: "period"; unit: PeriodUnit; at: string | null }
  | { kind: "custom"; from: string; to: string }
  /** An old preset that depends on today; the page swaps in what the server resolved. */
  | { kind: "legacy"; range: LegacyRange };

export type LegacyRange = "last_month" | "last_12_months";

/** What the control shows: the page swaps an old preset for a real period before it gets here. */
export type ShownPeriod = Exclude<Period, { kind: "legacy" }>;

/** The server refuses anything earlier, so a link from before then is read as no period at all. */
export const EARLIEST_YEAR = 1900;

export const PERIOD_UNITS: PeriodUnit[] = ["month", "quarter", "year"];

export const CURRENT_MONTH: ShownPeriod = {
  kind: "period",
  unit: "month",
  at: null,
};

/** What a valid `at` looks like for each unit. */
export const AT_PATTERN: Record<PeriodUnit, RegExp> = {
  month: /^\d{4}-(0[1-9]|1[0-2])$/,
  quarter: /^\d{4}-Q[1-4]$/,
  year: /^\d{4}$/,
};

/** The server's key for the current period of each unit; each ends today. */
const CURRENT_RANGE: Record<PeriodUnit, string> = {
  month: "this_month",
  quarter: "this_quarter",
  year: "ytd",
};

/** The `range` value the report API takes. */
export function rangeOf(period: Period): string {
  switch (period.kind) {
    case "custom":
      return `custom:${period.from}..${period.to}`;
    case "legacy":
      return period.range;
    case "period":
      return period.at === null
        ? CURRENT_RANGE[period.unit]
        : `${period.unit}:${period.at}`;
  }
}

/** The period of `unit` holding an ISO date. */
export function periodOf(unit: PeriodUnit, isoDate: string): string {
  const year = isoDate.slice(0, 4);
  const month = Number(isoDate.slice(5, 7));
  if (unit === "month") return isoDate.slice(0, 7);
  if (unit === "quarter") return `${year}-Q${Math.ceil(month / 3)}`;
  return year;
}

/** A period's position on its own scale (months, quarters, or years since year 0), for stepping. */
function toIndex(unit: PeriodUnit, at: string): number {
  const year = Number(at.slice(0, 4));
  if (unit === "month") return year * 12 + Number(at.slice(5, 7)) - 1;
  if (unit === "quarter") return year * 4 + Number(at.slice(6)) - 1;
  return year;
}

function fromIndex(unit: PeriodUnit, index: number): string {
  const pad = (n: number, size: number) => String(n).padStart(size, "0");
  if (unit === "month")
    return `${pad(Math.floor(index / 12), 4)}-${pad((index % 12) + 1, 2)}`;
  if (unit === "quarter")
    return `${pad(Math.floor(index / 4), 4)}-Q${(index % 4) + 1}`;
  return pad(index, 4);
}

/** The first and last month ("2026-10", "2026-12") of a period. */
function monthsOf(unit: PeriodUnit, at: string): [string, string] {
  if (unit === "month") return [at, at];
  const year = at.slice(0, 4);
  if (unit === "year") return [`${year}-01`, `${year}-12`];
  const first = (Number(at.slice(6)) - 1) * 3 + 1;
  const pad = (n: number) => String(n).padStart(2, "0");
  return [`${year}-${pad(first)}`, `${year}-${pad(first + 2)}`];
}

/** The current period is written as null, so a bookmark of it keeps following today. */
function normalize(unit: PeriodUnit, at: string, today?: string): ShownPeriod {
  const current = today ? periodOf(unit, today) : null;
  return { kind: "period", unit, at: at === current ? null : at };
}

/** True for the period holding today, the last one there is. */
export function isCurrentPeriod(period: Period, today?: string): boolean {
  if (period.kind !== "period") return false;
  if (period.at === null) return true;
  if (!today) return false;
  return (
    toIndex(period.unit, period.at) >=
    toIndex(period.unit, periodOf(period.unit, today))
  );
}

/** True for a period that starts after today, which the server refuses. */
export function isAfterToday(period: Period, today: string): boolean {
  if (period.kind !== "period" || period.at === null) return false;
  return (
    toIndex(period.unit, period.at) >
    toIndex(period.unit, periodOf(period.unit, today))
  );
}

/** The period one step before (-1) or after (1). Needs today when the period is the current one. */
export function stepPeriod(
  period: ShownPeriod,
  direction: -1 | 1,
  today: string,
): ShownPeriod {
  if (period.kind !== "period") return period;
  const at = period.at ?? periodOf(period.unit, today);
  const next = fromIndex(period.unit, toIndex(period.unit, at) + direction);
  return normalize(period.unit, next, today);
}

/**
 * The same moment seen as another unit. A bigger unit takes the period holding the start date
 * (December 2026 → Q4 2026 → 2026); a smaller one takes the last of its periods that has begun (a
 * past year → its December, the current year → the current month). A custom range takes the
 * period holding its start date.
 */
export function switchUnit(
  period: ShownPeriod,
  unit: PeriodUnit,
  today?: string,
): ShownPeriod {
  if (period.kind === "custom")
    return normalize(unit, periodOf(unit, period.from), today);
  // The current period of any unit holds today, so it stays the current one.
  if (period.at === null) return { kind: "period", unit, at: null };
  const [firstMonth, lastMonth] = monthsOf(period.unit, period.at);
  const bigger =
    PERIOD_UNITS.indexOf(unit) >= PERIOD_UNITS.indexOf(period.unit);
  if (bigger) return normalize(unit, periodOf(unit, `${firstMonth}-01`), today);
  let target = periodOf(unit, `${lastMonth}-01`);
  if (today && toIndex(unit, target) > toIndex(unit, periodOf(unit, today)))
    target = periodOf(unit, today);
  return normalize(unit, target, today);
}

/** An old preset as the period the server resolved it to (`from` and `to` from its response). */
export function resolveLegacy(
  period: Period & { kind: "legacy" },
  from: string,
  to: string,
): Period {
  return period.range === "last_month"
    ? { kind: "period", unit: "month", at: from.slice(0, 7) }
    : { kind: "custom", from, to };
}

const yearFormatter = new Intl.DateTimeFormat(undefined, {
  year: "numeric",
  timeZone: "UTC",
});

/** "2026" in the user's locale. Date.UTC gives a fixed moment, not the current time. */
export function formatYear(year: string): string {
  return yearFormatter.format(Date.UTC(Number(year), 0, 1));
}

/**
 * "December 2026", "Q4 2026", or "2026". The current period is named from today; before the first
 * report arrives there is no today yet, so the label is empty.
 */
export function periodLabel(period: Period, today?: string): string {
  if (period.kind !== "period") return "";
  const at = period.at ?? (today ? periodOf(period.unit, today) : null);
  if (at === null) return "";
  if (period.unit === "month") return formatMonth(at);
  if (period.unit === "quarter")
    return text.period.quarterLabel(
      Number(at.slice(6)),
      formatYear(at.slice(0, 4)),
    );
  return formatYear(at);
}

/** The words for a period, as the stepper or the custom chip shows them (and print repeats). */
export function describePeriod(period: Period, today?: string): string {
  if (period.kind === "custom")
    return text.period.customRange(
      formatDate(period.from),
      formatDate(period.to),
    );
  return periodLabel(period, today);
}
