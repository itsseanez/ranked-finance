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
import {
  rememberedScope as rememberedViewScope,
  rememberScope as rememberViewScope,
  scopeOf,
  type ViewScope,
} from "@/lib/view-scope";
import { parseTab, rememberTab, type TabKey } from "@/features/reports/tabs";

/**
 * Whose accounts the report covers: the household's shared accounts, or Just me (the accounts the
 * viewer owns: their private ones plus the shared ones they own).
 */
export type ReportScope = ViewScope;
export { scopeOf };
const SCOPE_KEY = "scope";

/** The report's period, scope, and filters, kept in the URL so a view can be bookmarked and reloaded. */
export type ReportParams = {
  period: Period;
  scope: ReportScope;
  accountIds: string[];
  categoryKeys: string[];
  merchantKeys: string[];
  /** Transactions with any of these tags. */
  tagIds: string[];
  /** Transactions with no tag; with `tagIds`, either counts. */
  untagged: boolean;
};

/** The URL keys for the filters, the same names the report API takes. Each list key repeats. */
const LIST_KEYS = {
  accountIds: "accountId",
  categoryKeys: "categoryKey",
  merchantKeys: "merchantKey",
  tagIds: "tagId",
} as const;
const UNTAGGED_KEY = "untagged";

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

/**
 * Reads the period, scope, and filters; any other parameter is ignored. A URL without a scope opens
 * in `remembered` (the one last picked in this browser), Household unless told otherwise.
 */
export function parseReportParams(
  search: URLSearchParams,
  remembered: ReportScope = "household",
): ReportParams {
  return {
    period: parsePeriod(search),
    scope: scopeOf(search.get(SCOPE_KEY)) ?? remembered,
    accountIds: values(search, LIST_KEYS.accountIds),
    categoryKeys: values(search, LIST_KEYS.categoryKeys),
    merchantKeys: values(search, LIST_KEYS.merchantKeys),
    tagIds: values(search, LIST_KEYS.tagIds),
    untagged: search.get(UNTAGGED_KEY) === "true",
  };
}

function appendFilters(search: URLSearchParams, params: ReportParams) {
  for (const [field, key] of Object.entries(LIST_KEYS)) {
    for (const value of params[field as keyof typeof LIST_KEYS]) {
      if (value.trim() !== "") search.append(key, value);
    }
  }
  if (params.untagged) search.set(UNTAGGED_KEY, "true");
}

/**
 * The page's query string. The current month is left out, and so is Household unless this browser
 * remembers Just me (then it's written out, so the link still means Household).
 */
export function toSearch(
  params: ReportParams,
  remembered: ReportScope = "household",
): URLSearchParams {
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
  if (params.scope === "me" || params.scope !== remembered)
    search.set(SCOPE_KEY, params.scope);
  appendFilters(search, params);
  return search;
}

/** The report API's query string: the period as one `range` value, the scope, then the filters. */
export function toApiSearch(params: ReportParams): URLSearchParams {
  const search = new URLSearchParams({
    range: rangeOf(params.period),
    scope: params.scope,
  });
  appendFilters(search, params);
  return search;
}

/**
 * The params a viewer may ask for. Guests own no accounts and the server refuses them Just me, so a
 * guest always sees the household, even from a link or a saved report that says Just me. In a
 * household of one person there is nothing to switch between: it is always Just me (all that
 * person's accounts), whatever the link or the remembered choice says.
 */
export const scopeFor = (
  params: ReportParams,
  canChooseScope: boolean,
  alone = false,
): ReportParams => {
  if (!canChooseScope) return { ...params, scope: "household" };
  return alone && params.scope !== "me" ? { ...params, scope: "me" } : params;
};

const SCOPE_STORAGE_KEY = "reports-scope";

/** The scope last picked on Reports in this browser (Household when none, or no storage). */
export const rememberedScope = (): ReportScope =>
  rememberedViewScope(SCOPE_STORAGE_KEY);

/** Remembers Reports' scope for the next visit; a browser that refuses storage just doesn't. */
export const rememberScope = (scope: ReportScope) =>
  rememberViewScope(SCOPE_STORAGE_KEY, scope);

/** No filters, for a report that starts fresh. */
export const NO_FILTERS = {
  accountIds: [],
  categoryKeys: [],
  merchantKeys: [],
  tagIds: [],
  untagged: false,
} satisfies Omit<ReportParams, "period" | "scope">;

/** How many filters are on; Untagged counts as one. */
export const filterCount = (params: ReportParams) =>
  params.accountIds.length +
  params.categoryKeys.length +
  params.merchantKeys.length +
  params.tagIds.length +
  (params.untagged ? 1 : 0);

export const hasFilters = (params: ReportParams) => filterCount(params) > 0;

/**
 * How the page writes its own URL: replace the entry (no back-button step per click) and keep the
 * scroll position, since the app shell otherwise jumps to the top (on phones through
 * ScrollRestoration, on desktop through its own version for the content column).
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

/**
 * The Top merchants card's view (`?merchantsView=`), remembered like the Spending view: the same
 * values, bars (the default) left out of the URL, an unknown value read as bars.
 */
const MERCHANTS_VIEW_KEY = "merchantsView";

export function parseMerchantsView(search: URLSearchParams): SpendingView {
  const value = search.get(MERCHANTS_VIEW_KEY);
  return SPENDING_VIEWS.find((v) => v === value) ?? "bars";
}

/** True when the URL names a merchants view this page knows. */
export const hasMerchantsView = (search: URLSearchParams): boolean =>
  SPENDING_VIEWS.some((v) => v === search.get(MERCHANTS_VIEW_KEY));

/** A copy of `search` with the merchants view set; bars is left out. */
export function withMerchantsView(
  search: URLSearchParams,
  view: SpendingView,
): URLSearchParams {
  const next = new URLSearchParams(search);
  next.delete(MERCHANTS_VIEW_KEY);
  if (view !== "bars") next.set(MERCHANTS_VIEW_KEY, view);
  return next;
}

/** The merchants view from the URL, and a setter that keeps everything else. */
export function useMerchantsView() {
  const [search, setSearch] = useSearchParams();
  const view = parseMerchantsView(search);
  const setView = useCallback(
    (next: SpendingView) =>
      setSearch((now) => withMerchantsView(now, next), IN_PAGE),
    [setSearch],
  );
  return [view, setView] as const;
}

/**
 * How the Income section is drawn (`?incomeView=`): Bars over time, a Donut, or a Table. Bars, the
 * default, is left out of the URL, and an unknown value reads as bars.
 */
export type IncomeView = "bars" | "donut" | "table";
const INCOME_VIEWS: IncomeView[] = ["bars", "donut", "table"];
const INCOME_VIEW_KEY = "incomeView";

export function parseIncomeView(search: URLSearchParams): IncomeView {
  const value = search.get(INCOME_VIEW_KEY);
  return INCOME_VIEWS.find((v) => v === value) ?? "bars";
}

/** True when the URL names an Income view this page knows. */
export const hasIncomeView = (search: URLSearchParams): boolean =>
  INCOME_VIEWS.some((v) => v === search.get(INCOME_VIEW_KEY));

/** A copy of `search` with the Income view set; bars is left out. */
export function withIncomeView(
  search: URLSearchParams,
  view: IncomeView,
): URLSearchParams {
  const next = new URLSearchParams(search);
  next.delete(INCOME_VIEW_KEY);
  if (view !== "bars") next.set(INCOME_VIEW_KEY, view);
  return next;
}

/** The Income view from the URL, and a setter that keeps everything else. */
export function useIncomeView() {
  const [search, setSearch] = useSearchParams();
  const view = parseIncomeView(search);
  const setView = useCallback(
    (next: IncomeView) =>
      setSearch((now) => withIncomeView(now, next), IN_PAGE),
    [setSearch],
  );
  return [view, setView] as const;
}

/**
 * How the Income section splits its money (`?incomeBy=`): by category or by payer. By category,
 * the default, is left out of the URL, and an unknown value reads as by category.
 */
export type IncomeBy = "category" | "payer";
const INCOME_BYS: IncomeBy[] = ["category", "payer"];
const INCOME_BY_KEY = "incomeBy";

export function parseIncomeBy(search: URLSearchParams): IncomeBy {
  const value = search.get(INCOME_BY_KEY);
  return INCOME_BYS.find((v) => v === value) ?? "category";
}

/** True when the URL names an Income split this page knows. */
export const hasIncomeBy = (search: URLSearchParams): boolean =>
  INCOME_BYS.some((v) => v === search.get(INCOME_BY_KEY));

/** A copy of `search` with the Income split set; by category is left out. */
export function withIncomeBy(
  search: URLSearchParams,
  by: IncomeBy,
): URLSearchParams {
  const next = new URLSearchParams(search);
  next.delete(INCOME_BY_KEY);
  if (by !== "category") next.set(INCOME_BY_KEY, by);
  return next;
}

/** The Income split from the URL, and a setter that keeps everything else. */
export function useIncomeBy() {
  const [search, setSearch] = useSearchParams();
  const by = parseIncomeBy(search);
  const setBy = useCallback(
    (next: IncomeBy) => setSearch((now) => withIncomeBy(now, next), IN_PAGE),
    [setSearch],
  );
  return [by, setBy] as const;
}

/** The open tab (`?tab=spending`). Kept out of ReportParams: it changes no numbers or API call. */
const TAB_KEY = "tab";

/** A copy of `search` with the tab set, or removed when null. */
export function withTab(
  search: URLSearchParams,
  tab: TabKey | null,
): URLSearchParams {
  const next = new URLSearchParams(search);
  next.delete(TAB_KEY);
  if (tab) next.set(TAB_KEY, tab);
  return next;
}

/**
 * The URL's tab (null when it names none, or one this page doesn't know), and a setter that writes
 * it and, when `remember` (no saved report open), remembers it in this browser. Never touches the
 * server.
 */
export function useReportTab(remember = true) {
  const [search, setSearch] = useSearchParams();
  const tab = parseTab(search.get(TAB_KEY));
  const setTab = useCallback(
    (next: TabKey) => {
      if (remember) rememberTab(next);
      setSearch((now) => withTab(now, next), IN_PAGE);
    },
    [setSearch, remember],
  );
  return [tab, setTab] as const;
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
 * (null for your layout), period, filters, Spending, merchants, and Income views, and tab (null
 * leaves it out, so the page falls back to its default). Only an explicit open calls it; a
 * reload keeps whatever the URL already says.
 */
export function useReportId() {
  const [search, setSearch] = useSearchParams();
  const id = parseReportId(search);
  const show = useCallback(
    (
      next: string | null,
      params: ReportParams,
      view: SpendingView,
      tab: TabKey | null,
      merchantsView: SpendingView = "bars",
      incomeView: IncomeView = "bars",
      incomeBy: IncomeBy = "category",
    ) =>
      setSearch(
        withTab(
          withReportId(
            withIncomeBy(
              withIncomeView(
                withMerchantsView(
                  withSpendingView(toSearch(params, rememberedScope()), view),
                  merchantsView,
                ),
                incomeView,
              ),
              incomeBy,
            ),
            next,
          ),
          tab,
        ),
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
  // Read each render: picking a scope remembers it before the URL changes, so the two agree.
  const remembered = rememberedScope();
  const params = useMemo(
    () => parseReportParams(new URLSearchParams(key), remembered),
    [key, remembered],
  );
  const setParams = useCallback(
    // The Spending, merchants, and Income views, the open report, and the tab ride along, so changing the period keeps them.
    (next: ReportParams) =>
      setSearch(
        (now) =>
          withTab(
            withReportId(
              withIncomeBy(
                withIncomeView(
                  withMerchantsView(
                    withSpendingView(
                      toSearch(next, rememberedScope()),
                      parseSpendingView(now),
                    ),
                    parseMerchantsView(now),
                  ),
                  parseIncomeView(now),
                ),
                parseIncomeBy(now),
              ),
              parseReportId(now),
            ),
            parseTab(now.get(TAB_KEY)),
          ),
        IN_PAGE,
      ),
    [setSearch],
  );
  return [params, setParams] as const;
}
