import { useQuery } from "@tanstack/react-query";
import { apiFetch } from "@/lib/api-client";
import type { components } from "@/lib/api-schema";
import { netWorthQueryKey } from "@/lib/query-keys";

export type NetWorth = components["schemas"]["NetWorthResponse"];

/** The live total, this week's change, and the account groups. */
export function useNetWorth() {
  return useQuery({
    queryKey: netWorthQueryKey,
    queryFn: () => apiFetch<NetWorth>("/api/v1/net-worth"),
  });
}
