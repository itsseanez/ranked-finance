import {
  useInfiniteQuery,
  useMutation,
  useQuery,
  useQueryClient,
} from "@tanstack/react-query";
import { apiFetch } from "@/lib/api-client";
import type { components } from "@/lib/api-schema";

export type TransactionRow = components["schemas"]["TransactionRow"];
export type TransactionPage = components["schemas"]["TransactionPage"];
export type TransferGroup = components["schemas"]["TransferGroupResponse"];
type TransferGroupPage = components["schemas"]["TransferGroupPage"];
export type CategoryGroup = components["schemas"]["CategoryGroupResponse"];
type ReviewCount = components["schemas"]["ReviewCountResponse"];

const reviewKey = ["review"] as const;
const countKey = [...reviewKey, "count"] as const;
const uncategorizedKey = [...reviewKey, "uncategorized"] as const;
const transfersKey = [...reviewKey, "transfers"] as const;
const categoriesKey = ["categories"] as const;

const PAGE_SIZE = 25;
const TRANSFER_PAGE_SIZE = 20;

/** uncategorized + transfers, for the sidebar and the Review section. */
export function useReviewCount() {
  return useQuery({
    queryKey: countKey,
    queryFn: () => apiFetch<ReviewCount>("/api/v1/review/count"),
  });
}

export function useCategories() {
  return useQuery({
    queryKey: categoriesKey,
    queryFn: () => apiFetch<CategoryGroup[]>("/api/v1/categories"),
    staleTime: 5 * 60_000,
  });
}

/** Cursor pages; `next` is opaque and null at the end. */
export function useUncategorized() {
  return useInfiniteQuery({
    queryKey: uncategorizedKey,
    initialPageParam: undefined as string | undefined,
    queryFn: ({ pageParam }) => {
      const params = new URLSearchParams({ limit: String(PAGE_SIZE) });
      if (pageParam) params.set("before", pageParam);
      return apiFetch<TransactionPage>(
        `/api/v1/review/uncategorized?${params}`,
      );
    },
    getNextPageParam: (last) => last.next ?? undefined,
  });
}

/** Cursor pages of transfer cards, newest outflow first; `next` is opaque and null at the end. */
export function useTransferSuggestions() {
  return useInfiniteQuery({
    queryKey: transfersKey,
    initialPageParam: undefined as string | undefined,
    queryFn: ({ pageParam }) => {
      const params = new URLSearchParams({
        limit: String(TRANSFER_PAGE_SIZE),
      });
      if (pageParam) params.set("before", pageParam);
      return apiFetch<TransferGroupPage>(`/api/v1/review/transfers?${params}`);
    },
    getNextPageParam: (last) => last.next ?? undefined,
  });
}

function useReviewMutation<V>(mutationFn: (variables: V) => Promise<unknown>) {
  const client = useQueryClient();
  return useMutation({
    mutationFn,
    // Count, uncategorized list, and transfer list all sit under ["review"]. Refresh even after a
    // failure: a conflict or a partly applied change means the lists are stale.
    onSettled: () => client.invalidateQueries({ queryKey: reviewKey }),
  });
}

export function useSetCategory() {
  return useReviewMutation(
    ({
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
  );
}

export function useConfirmTransfer() {
  return useReviewMutation((suggestionId: string) =>
    apiFetch<null>(`/api/v1/transfers/${suggestionId}/confirm`, {
      method: "POST",
    }),
  );
}

/** Dismisses every given suggestion ("None of these" passes all of an outflow's candidates). */
export function useDismissTransfers() {
  return useReviewMutation(async (suggestionIds: string[]) => {
    const results = await Promise.allSettled(
      suggestionIds.map((id) =>
        apiFetch<null>(`/api/v1/transfers/${id}/dismiss`, { method: "POST" }),
      ),
    );
    const failed = results.find((r) => r.status === "rejected");
    if (failed) throw failed.reason;
  });
}
