import {
  useMutation,
  useQuery,
  useQueryClient,
  type QueryClient,
} from "@tanstack/react-query";
import { apiFetch } from "@/lib/api-client";
import type { components } from "@/lib/api-schema";
import {
  accountTransactionsQueryKey,
  categoriesQueryKey,
  netWorthQueryKey,
  planQueryKey,
  ranksQueryKey,
  reportsQueryKey,
  reviewQueryKey,
} from "@/lib/query-keys";

/**
 * Categories and setting a transaction's category. Shared because Money's Review list and an
 * account's transaction list both change categories.
 */
export type CategoryGroup = components["schemas"]["CategoryGroupResponse"];
export type TransactionRow = components["schemas"]["TransactionRow"];

/**
 * What's built from transactions: Money's Review, every account's transaction list, and Reports
 * (its totals, and saved reports, whose account filters drop a deleted account). A category
 * change or a delete that removes transactions refreshes them.
 */
export function invalidateTransactionData(client: QueryClient) {
  return Promise.all([
    client.invalidateQueries({ queryKey: reviewQueryKey }),
    client.invalidateQueries({ queryKey: accountTransactionsQueryKey }),
    client.invalidateQueries({ queryKey: reportsQueryKey }),
  ]);
}

/** Leaf categories by group; Uncategorized is left out (it can't be chosen). */
export function useCategories(enabled = true) {
  return useQuery({
    queryKey: categoriesQueryKey,
    queryFn: () => apiFetch<CategoryGroup[]>("/api/v1/categories"),
    enabled,
    staleTime: 5 * 60_000,
  });
}

export function useSetCategory() {
  const client = useQueryClient();
  return useMutation({
    mutationFn: ({
      id,
      categoryKey,
      alwaysForMerchant,
    }: {
      id: string;
      categoryKey: string;
      alwaysForMerchant: boolean;
    }) =>
      apiFetch<TransactionRow>(`/api/v1/transactions/${id}/category`, {
        method: "PATCH",
        body: JSON.stringify({ categoryKey, alwaysForMerchant }),
      }),
    // A category (and a rule for the merchant) can change the Review lists, any account's
    // transaction list, and the totals. Refresh even after a failure: a conflict means the lists
    // are stale.
    onSettled: () =>
      Promise.all([
        invalidateTransactionData(client),
        client.invalidateQueries({ queryKey: netWorthQueryKey }),
        // Spending, income, and money invested are read by category, and ranks read those.
        client.invalidateQueries({ queryKey: ranksQueryKey }),
        client.invalidateQueries({ queryKey: planQueryKey }),
      ]),
  });
}
