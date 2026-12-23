import { useCallback, useMemo } from "react";
import { useSearchParams } from "react-router";
import {
  AT_PATTERN,
  CURRENT_MONTH,
  EARLIEST_YEAR,
  PERIOD_UNITS,
  rangeOf,
  type Period,
} from "@/features/reports/period";

/** The report's period and filters, kept in the URL so a view can be bookmarked and reloaded. */
export type ReportParams = {
  period: Period;
  accountIds: string[];
  categoryKeys: string[];
  merchantKeys: string[];
};

/** The URL keys for the filters, the same names the report API takes. Each list key repeats. */
const LIST_KEYS = {
  accountIds: "accountId",
  categoryKeys: "categoryKey",
  merchantKeys: "merchantKey",
} as const;

// An empty value would reach the API as accountId= and fail validation, so it never counts.
const values = (search: URLSearchParams, key: string) => [
  ...new Set(search.getAll(key).filter((v) => v.trim() !== "")),
];

const ISO_DATE = /^\d{4}-\d{2}-\d{2}$/;

/** True when a date or period ("2026-12-01", "2026-Q4", "2026") starts in 1900 or later. */
const fromEarliest = (value: string) =>
  Number(value.slice(0, 4)) >= EARLIEST_YEAR;

const custom = (from: string, to: string): Period | null =>
  ISO_DATE.test(from) && ISO_DATE.test(to) && fromEarliest(from)
    ? { kind: "custom", from, to }
    : null;

/** A link from before the period stepper (`range=...`), on the closest period. */
function fromOldRange(range: string): Period | null {
  if (range === "this_month") return CURRENT_MONTH;
  if (range === "ytd") return { kind: "period", unit: "year", at: null };
  if (range === "last_month" || range === "last_12_months")
    return { kind: "legacy", range };
  if (range.startsWith("year:")) {
    const at = range.slice(5);
    return AT_PATTERN.year.test(at) && fromEarliest(at)
      ? { kind: "period", unit: "year", at }
      : null;
  }
  if (range.startsWith("custom:")) {
    const [from = "", to = ""] = range.slice(7).split("..");
    return custom(from, to);
  }
  return null;
}

/**
 * The period from `?period=month&at=2026-12`, `?from=...&to=...` (custom), or an old `?range=`.
 * Anything it can't read, or that starts before 1900, is the current month; a malformed `at` keeps its
 * unit and means the current one.
 */
function parsePeriod(search: URLSearchParams): Period {
  const from = search.get("from");
  const to = search.get("to");
  if (from !== null || to !== null)
    return custom(from ?? "", to ?? "") ?? CURRENT_MONTH;
  const unit = PERIOD_UNITS.find((u) => u === search.get("period"));
  if (unit) {
    const at = search.get("at");
    if (at === null || !AT_PATTERN[unit].test(at))
      return { kind: "period", unit, at: null };
    // Before 1900 the server refuses it, and nothing earlier can be stepped back out of.
    return fromEarliest(at) ? { kind: "period", unit, at } : CURRENT_MONTH;
  }
  if (search.has("period")) return CURRENT_MONTH;
  const range = search.get("range")?.trim();
  return (range && fromOldRange(range)) || CURRENT_MONTH;
}

/** Reads the period and filters; any other parameter is ignored. */
export function parseReportParams(search: URLSearchParams): ReportParams {
  return {
    period: parsePeriod(search),
    accountIds: values(search, LIST_KEYS.accountIds),
    categoryKeys: values(search, LIST_KEYS.categoryKeys),
    merchantKeys: values(search, LIST_KEYS.merchantKeys),
  };
}

function appendFilters(search: URLSearchParams, params: ReportParams) {
  for (const [field, key] of Object.entries(LIST_KEYS)) {
    for (const value of params[field as keyof typeof LIST_KEYS]) {
      if (value.trim() !== "") search.append(key, value);
    }
  }
}

/** The page's query string. The current month, the default, is left out. */
export function toSearch(params: ReportParams): URLSearchParams {
  const search = new URLSearchParams();
  const { period } = params;
  if (period.kind === "custom") {
    search.set("from", period.from);
    search.set("to", period.to);
  } else if (period.kind === "legacy") {
    search.set("range", period.range);
  } else if (period.unit !== "month" || period.at !== null) {
    search.set("period", period.unit);
    if (period.at !== null) search.set("at", period.at);
  }
  appendFilters(search, params);
  return search;
}

/** The report API's query string: the period as one `range` value, then the filters. */
export function toApiSearch(params: ReportParams): URLSearchParams {
  const search = new URLSearchParams({ range: rangeOf(params.period) });
  appendFilters(search, params);
  return search;
}

export const hasFilters = (params: ReportParams) =>
  params.accountIds.length +
    params.categoryKeys.length +
    params.merchantKeys.length >
  0;

/**
 * How the page writes its own URL: replace the entry (no back-button step per click) and keep the
 * scroll position, since the app shell's ScrollRestoration otherwise jumps to the top.
 */
const IN_PAGE = { replace: true, preventScrollReset: true } as const;

/** How the Spending section is drawn. Kept out of ReportParams: it changes no numbers or API call. */
export type SpendingView = "bars" | "donut" | "table";
const SPENDING_VIEWS: SpendingView[] = ["bars", "donut", "table"];
const SPENDING_VIEW_KEY = "spendingView";

export function parseSpendingView(search: URLSearchParams): SpendingView {
  const value = search.get(SPENDING_VIEW_KEY);
  return SPENDING_VIEWS.find((v) => v === value) ?? "bars";
}

/** True when the URL names a Spending view this page knows (an unknown one is ignored). */
export const hasSpendingView = (search: URLSearchParams): boolean =>
  SPENDING_VIEWS.some((v) => v === search.get(SPENDING_VIEW_KEY));

/** A copy of `search` with the view set; bars, the default, is left out. */
export function withSpendingView(
  search: URLSearchParams,
  view: SpendingView,
): URLSearchParams {
  const next = new URLSearchParams(search);
  next.delete(SPENDING_VIEW_KEY);
  if (view !== "bars") next.set(SPENDING_VIEW_KEY, view);
  return next;
}

/** The Spending view from the URL, and a setter that keeps the period and filters. */
export function useSpendingView() {
  const [search, setSearch] = useSearchParams();
  const view = parseSpendingView(search);
  const setView = useCallback(
    (next: SpendingView) =>
      setSearch((now) => withSpendingView(now, next), IN_PAGE),
    [setSearch],
  );
  return [view, setView] as const;
}

/** The open saved report's id (`?report=<uuid>`), kept beside the period and filters it was opened with. */
const REPORT_KEY = "report";

export const parseReportId = (search: URLSearchParams): string | null =>
  search.get(REPORT_KEY)?.trim() || null;

/** A copy of `search` with the open report set, or removed when null. */
function withReportId(search: URLSearchParams, id: string | null) {
  const next = new URLSearchParams(search);
  next.delete(REPORT_KEY);
  if (id) next.set(REPORT_KEY, id);
  return next;
}

/**
 * The open saved report's id, and `show`, which writes a whole report into the URL at once: its id
 * (null for your layout), period, filters, and Spending view. Only an explicit open calls it; a
 * reload keeps whatever the URL already says.
 */
export function useReportId() {
  const [search, setSearch] = useSearchParams();
  const id = parseReportId(search);
  const show = useCallback(
    (next: string | null, params: ReportParams, view: SpendingView) =>
      setSearch(
        withReportId(withSpendingView(toSearch(params), view), next),
        IN_PAGE,
      ),
    [setSearch],
  );
  return [id, show] as const;
}

/** The page's params from the URL, and a setter that writes them back (replacing, not pushing). */
export function useReportParams() {
  const [search, setSearch] = useSearchParams();
  const key = search.toString();
  const params = useMemo(
    () => parseReportParams(new URLSearchParams(key)),
    [key],
  );
  const setParams = useCallback(
    // The Spending view and the open report ride along, so changing the period keeps them.
    (next: ReportParams) =>
      setSearch(
        (now) =>
          withReportId(
            withSpendingView(toSearch(next), parseSpendingView(now)),
            parseReportId(now),
          ),
        IN_PAGE,
      ),
    [setSearch],
  );
  return [params, setParams] as const;
}
