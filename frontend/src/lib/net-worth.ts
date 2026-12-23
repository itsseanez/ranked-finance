import { keepPreviousData, useQuery } from "@tanstack/react-query";
import { apiFetch } from "@/lib/api-client";
import type { components } from "@/lib/api-schema";
import { netWorthQueryKey } from "@/lib/query-keys";
import type { ViewScope } from "@/lib/view-scope";

export type NetWorthPoint = components["schemas"]["NetWorthPoint"];
export type NetWorth = components["schemas"]["NetWorthResponse"];
export type NetWorthGroup = components["schemas"]["NetWorthGroup"];
export type NetWorthAccount = components["schemas"]["NetWorthAccount"];
export type Sparklines = components["schemas"]["SparklinesResponse"];
type NetWorthHistory = components["schemas"]["NetWorthHistoryResponse"];

export type HistoryRange = "30d" | "ytd" | "1y" | "all";

/**
 * Household (the default) leaves `scope` out of the request, so its URL and cache entry are the
 * ones every other reader shares; Just me adds `scope=me`. Both sit under the net-worth key, so
 * whatever refreshes net worth refreshes both.
 */
const withScope = (params: URLSearchParams, scope: ViewScope) => {
  if (scope === "me") params.set("scope", scope);
  const query = params.toString();
  return query ? `?${query}` : "";
};

/**
 * The live total, this week's change, and the account groups. Every reader shares one query;
 * Home's Just me (`scope` "me") is the viewer's own accounts, their private ones counted.
 */
export function useNetWorth(scope: ViewScope = "household") {
  return useQuery({
    queryKey:
      scope === "household" ? netWorthQueryKey : [...netWorthQueryKey, scope],
    queryFn: () =>
      apiFetch<NetWorth>(
        `/api/v1/net-worth${withScope(new URLSearchParams(), scope)}`,
      ),
  });
}

/**
 * One point per day; the last point is the live total. With a group (an account type key such as
 * "loans"), the line is that group's total instead of the whole net worth. NetWorthCard (on Home)
 * reads it.
 */
export function useNetWorthHistory(
  range: HistoryRange,
  group?: string,
  scope: ViewScope = "household",
) {
  const params = new URLSearchParams({ range });
  if (group) params.set("group", group);
  return useQuery({
    queryKey: [...netWorthQueryKey, "history", range, group ?? "all", scope],
    queryFn: () =>
      apiFetch<NetWorthHistory>(
        `/api/v1/net-worth/history${withScope(params, scope)}`,
      ),
    // Keep the old line on screen while another range or group loads, so the card doesn't jump.
    placeholderData: keepPreviousData,
  });
}

/**
 * Every visible account's and group's last-30-days line and percent. A separate request so the
 * panel shows balances at once; if it fails the lines are just left out. Sits under the net-worth
 * key, so whatever refreshes net worth refreshes the lines too.
 */
export function useSparklines() {
  return useQuery({
    queryKey: [...netWorthQueryKey, "sparklines"],
    queryFn: () => apiFetch<Sparklines>("/api/v1/net-worth/sparklines"),
  });
}
