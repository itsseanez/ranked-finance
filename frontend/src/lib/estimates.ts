import { useMutation, useQueryClient } from "@tanstack/react-query";
import { apiFetch } from "@/lib/api-client";
import { planQueryKey, ranksQueryKey } from "@/lib/query-keys";

/** Which growth rate projected dates assume. The rates themselves come from the server. */
export type EstimateView = "conservative" | "standard" | "generous";

/**
 * Saves the estimate view for this user. Ranks, Plan, and Home all refetch, so every page's dates
 * move at once. The rank itself never changes: it never uses an estimate.
 */
export function useSetEstimateView() {
  const client = useQueryClient();
  return useMutation({
    mutationFn: (estimateView: EstimateView) =>
      apiFetch<void>("/api/v1/me/estimate-view", {
        method: "PUT",
        body: JSON.stringify({ estimateView }),
      }),
    onSuccess: () =>
      Promise.all([
        client.invalidateQueries({ queryKey: ["me"] }),
        client.invalidateQueries({ queryKey: ranksQueryKey }),
        client.invalidateQueries({ queryKey: planQueryKey }),
      ]),
  });
}
