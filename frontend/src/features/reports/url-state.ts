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

/** The page's params from the URL, and a setter that writes them back (replacing, not pushing). */
export function useReportParams() {
  const [search, setSearch] = useSearchParams();
  const key = search.toString();
  const params = useMemo(
    () => parseReportParams(new URLSearchParams(key)),
    [key],
  );
  const setParams = useCallback(
    (next: ReportParams) => setSearch(toSearch(next), { replace: true }),
    [setSearch],
  );
  return [params, setParams] as const;
}
