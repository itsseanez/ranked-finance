import { useCallback, useMemo } from "react";
import { useSearchParams } from "react-router";

/** The report's range and filters, kept in the URL so a view can be bookmarked and reloaded. */
export type ReportParams = {
  range: string;
  accountIds: string[];
  categoryKeys: string[];
  merchantKeys: string[];
};

/** The backend's default; left out of the URL so a plain /reports means Last 12 months. */
export const DEFAULT_RANGE = "last_12_months";

/** The URL keys, the same names the report API takes. Each list key repeats. */
const LIST_KEYS = {
  accountIds: "accountId",
  categoryKeys: "categoryKey",
  merchantKeys: "merchantKey",
} as const;

// An empty value would reach the API as accountId= and fail validation, so it never counts.
const values = (search: URLSearchParams, key: string) => [
  ...new Set(search.getAll(key).filter((v) => v.trim() !== "")),
];

/** Reads range and filters; any other parameter is ignored. */
export function parseReportParams(search: URLSearchParams): ReportParams {
  return {
    range: search.get("range")?.trim() || DEFAULT_RANGE,
    accountIds: values(search, LIST_KEYS.accountIds),
    categoryKeys: values(search, LIST_KEYS.categoryKeys),
    merchantKeys: values(search, LIST_KEYS.merchantKeys),
  };
}

/** The query string for both the page URL and the report API. */
export function toSearch(params: ReportParams): URLSearchParams {
  const search = new URLSearchParams();
  if (params.range && params.range !== DEFAULT_RANGE) {
    search.set("range", params.range);
  }
  for (const [field, key] of Object.entries(LIST_KEYS)) {
    for (const value of params[field as keyof typeof LIST_KEYS]) {
      if (value.trim() !== "") search.append(key, value);
    }
  }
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

/** The Spending view from the URL, and a setter that keeps the range and filters. */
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

/** The page's params from the URL, and a setter that writes them back (replacing, not pushing). */
export function useReportParams() {
  const [search, setSearch] = useSearchParams();
  const key = search.toString();
  const params = useMemo(
    () => parseReportParams(new URLSearchParams(key)),
    [key],
  );
  const setParams = useCallback(
    // The Spending view rides along, so changing the range keeps it.
    (next: ReportParams) =>
      setSearch(
        (now) => withSpendingView(toSearch(next), parseSpendingView(now)),
        IN_PAGE,
      ),
    [setSearch],
  );
  return [params, setParams] as const;
}
