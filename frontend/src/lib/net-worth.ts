import { keepPreviousData, useQuery } from "@tanstack/react-query";
import { apiFetch } from "@/lib/api-client";
import type { components } from "@/lib/api-schema";
import { netWorthQueryKey } from "@/lib/query-keys";

export type NetWorthPoint = components["schemas"]["NetWorthPoint"];
export type NetWorth = components["schemas"]["NetWorthResponse"];
export type NetWorthGroup = components["schemas"]["NetWorthGroup"];
export type NetWorthAccount = components["schemas"]["NetWorthAccount"];
export type Sparklines = components["schemas"]["SparklinesResponse"];
type NetWorthHistory = components["schemas"]["NetWorthHistoryResponse"];

export type HistoryRange = "30d" | "ytd" | "1y" | "all";

/** The live total, this week's change, and the account groups. Every reader shares one query. */
export function useNetWorth() {
  return useQuery({
    queryKey: netWorthQueryKey,
    queryFn: () => apiFetch<NetWorth>("/api/v1/net-worth"),
  });
}

/**
 * One point per day; the last point is the live total. With a group (an account type key such as
 * "loans"), the line is that group's total instead of the whole net worth. NetWorthCard (on Home)
 * reads it.
 */
export function useNetWorthHistory(range: HistoryRange, group?: string) {
  const params = new URLSearchParams({ range });
  if (group) params.set("group", group);
  return useQuery({
    queryKey: [...netWorthQueryKey, "history", range, group ?? "all"],
    queryFn: () =>
      apiFetch<NetWorthHistory>(`/api/v1/net-worth/history?${params}`),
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
