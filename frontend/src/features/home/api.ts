import { keepPreviousData, useQuery } from "@tanstack/react-query";
import { apiFetch } from "@/lib/api-client";
import type { components } from "@/lib/api-schema";
import { netWorthQueryKey } from "@/lib/query-keys";

export type NetWorth = components["schemas"]["NetWorthResponse"];
export type NetWorthPoint = components["schemas"]["NetWorthPoint"];
type NetWorthHistory = components["schemas"]["NetWorthHistoryResponse"];

export type HistoryRange = "30d" | "ytd" | "1y" | "all";

/** The live total, this week's change, and the account groups. */
export function useNetWorth() {
  return useQuery({
    queryKey: netWorthQueryKey,
    queryFn: () => apiFetch<NetWorth>("/api/v1/net-worth"),
  });
}

/** One point per day; the last point is the live total. */
export function useNetWorthHistory(range: HistoryRange) {
  return useQuery({
    queryKey: [...netWorthQueryKey, "history", range],
    queryFn: () =>
      apiFetch<NetWorthHistory>(`/api/v1/net-worth/history?range=${range}`),
    // Keep the old line on screen while another range loads, so the card doesn't jump.
    placeholderData: keepPreviousData,
  });
}
