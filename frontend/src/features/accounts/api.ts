import {
  useInfiniteQuery,
  useMutation,
  useQuery,
  useQueryClient,
  type QueryClient,
} from "@tanstack/react-query";
import { ApiError, apiFetch } from "@/lib/api-client";
import type { components } from "@/lib/api-schema";
import { invalidateTransactionData } from "@/lib/categories";
import {
  accountHealthQueryKey,
  accountsQueryKey,
  accountTransactionsQueryKey,
  connectionsQueryKey,
  netWorthQueryKey,
  planQueryKey,
  ranksQueryKey,
} from "@/lib/query-keys";

export type Account = components["schemas"]["AccountResponse"];
export type AccountHealth = components["schemas"]["AccountHealthResponse"];
export type AccountMatch = components["schemas"]["AccountMatch"];
export type CreateManualAccount =
  components["schemas"]["CreateManualAccountRequest"];
export type UpdateAccount = components["schemas"]["UpdateAccountRequest"];
export type AccountTransactionPage =
  components["schemas"]["AccountTransactionPage"];
export type MonthFlow = components["schemas"]["MonthFlow"];

const BASE = "/api/v1/accounts";

/** Transactions with any of these tags, with none, or either. */
export type TagFilter = { tagIds: string[]; untagged: boolean };
const NO_TAG_FILTER: TagFilter = { tagIds: [], untagged: false };

const json = (method: string, body: unknown): RequestInit => ({
  method,
  body: JSON.stringify(body),
});

/** Every change to an account can change the list, the health line, net worth, and ranks. */
function invalidateAccounts(client: QueryClient) {
  return Promise.all([
    client.invalidateQueries({ queryKey: accountsQueryKey }),
    client.invalidateQueries({ queryKey: accountHealthQueryKey }),
    client.invalidateQueries({ queryKey: netWorthQueryKey }),
    client.invalidateQueries({ queryKey: ranksQueryKey }),
    client.invalidateQueries({ queryKey: planQueryKey }),
  ]);
}

export function useAccounts(enabled = true) {
  return useQuery({
    queryKey: accountsQueryKey,
    queryFn: () => apiFetch<Account[]>(BASE),
    enabled,
  });
}

/** One account, for its detail page. Under the accounts key, so every account change refreshes it. */
export function useAccount(id: string) {
  return useQuery({
    queryKey: [...accountsQueryKey, id],
    queryFn: () => apiFetch<Account>(`${BASE}/${id}`),
  });
}

/**
 * Cursor pages of one account's transactions, newest first; a new search or tag filter starts from
 * the top.
 * With `around` (a transaction id, from the command bar) the first page is the one holding that
 * row. An id the account doesn't have answers 404, which opens the normal first page instead.
 */
export function useAccountTransactions(
  id: string,
  q: string,
  around?: string,
  { tagIds, untagged }: TagFilter = NO_TAG_FILTER,
) {
  return useInfiniteQuery({
    queryKey: [
      ...accountTransactionsQueryKey,
      id,
      q,
      around ?? null,
      tagIds,
      untagged,
    ],
    initialPageParam: undefined as string | undefined,
    queryFn: async ({ pageParam }) => {
      const fetchPage = (anchor?: string) => {
        const params = new URLSearchParams();
        if (pageParam) params.set("cursor", pageParam);
        if (q) params.set("q", q);
        for (const tagId of tagIds) params.append("tagId", tagId);
        if (untagged) params.set("untagged", "true");
        if (anchor) params.set("around", anchor);
        return apiFetch<AccountTransactionPage>(
          `${BASE}/${id}/transactions?${params}`,
        );
      };
      if (!around || pageParam) return fetchPage();
      try {
        return await fetchPage(around);
      } catch (error) {
        if (error instanceof ApiError && error.status === 404)
          return fetchPage();
        throw error;
      }
    },
    getNextPageParam: (last) => last.nextCursor ?? undefined,
  });
}

/** "{n} up to date · {m} need attention", shown in the sidebar and the phone menu. */
export function useAccountHealth() {
  return useQuery({
    queryKey: accountHealthQueryKey,
    queryFn: () => apiFetch<AccountHealth>(`${BASE}/health`),
  });
}

/** Existing accounts that look like the one about to be created. Reads only; changes nothing. */
export function useFindMatches() {
  return useMutation({
    mutationFn: (request: CreateManualAccount) =>
      apiFetch<AccountMatch[]>(`${BASE}/matches`, json("POST", request)),
  });
}

function useAccountMutation<V>(mutationFn: (variables: V) => Promise<unknown>) {
  const client = useQueryClient();
  return useMutation({
    mutationFn,
    onSuccess: () => invalidateAccounts(client),
  });
}

export function useCreateManualAccount() {
  return useAccountMutation((request: CreateManualAccount) =>
    apiFetch<Account>(`${BASE}/manual`, json("POST", request)),
  );
}

export function useSetBalance() {
  return useAccountMutation(
    ({ id, balance }: { id: string; balance: string }) =>
      apiFetch<Account>(`${BASE}/${id}/balance`, json("PUT", { balance })),
  );
}

/** A null field is left alone; a blank apr, minimumPayment, or monthlyContribution clears it. */
export function useUpdateAccount() {
  return useAccountMutation(
    ({ id, changes }: { id: string; changes: UpdateAccount }) =>
      apiFetch<Account>(`${BASE}/${id}`, json("PATCH", changes)),
  );
}

export function useCloseAccount() {
  return useAccountMutation(
    ({ id, closedOn }: { id: string; closedOn: string }) =>
      apiFetch<Account>(`${BASE}/${id}/close`, json("POST", { closedOn })),
  );
}

export function useReopenAccount() {
  return useAccountMutation((id: string) =>
    apiFetch<Account>(`${BASE}/${id}/reopen`, { method: "POST" }),
  );
}

/**
 * Answers "Is this the same as …?" for a linked account. A manual account's id folds the linked
 * account into it (the manual account is what's left); null means "no", and the account counts.
 */
export function useSameAs() {
  return useAccountMutation(
    ({ id, manualAccountId }: { id: string; manualAccountId: string | null }) =>
      apiFetch<Account>(
        `${BASE}/${id}/same-as`,
        json("POST", { manualAccountId }),
      ),
  );
}

/** Puts a home back on its address's estimate after a value entered by hand. */
export function useRevalue() {
  return useAccountMutation((id: string) =>
    apiFetch<Account>(`${BASE}/${id}/revalue`, { method: "POST" }),
  );
}

/**
 * Deleting removes the account's transactions and balance history too, so beyond the usual
 * account keys the review lists, transaction lists, and connections (a card's account list) are
 * read again.
 *
 * `onDeleted` runs here, before anything is read again, rather than in a `mutate` callback: a page
 * showing the deleted account would refetch it, get a 404, and unmount the dialog, and TanStack
 * Query skips `mutate` callbacks once their component is gone. The deleted account's own queries
 * are removed, not refetched, since they can only answer 404 now.
 */
export function useDeleteAccount({
  onDeleted,
}: { onDeleted?: () => void } = {}) {
  const client = useQueryClient();
  return useMutation({
    mutationFn: (id: string) =>
      apiFetch<null>(`${BASE}/${id}`, { method: "DELETE" }),
    onSuccess: (_data, id) => {
      onDeleted?.();
      client.removeQueries({ queryKey: [...accountsQueryKey, id] });
      client.removeQueries({ queryKey: [...accountTransactionsQueryKey, id] });
      return Promise.all([
        invalidateAccounts(client),
        invalidateTransactionData(client),
        client.invalidateQueries({ queryKey: connectionsQueryKey }),
      ]);
    },
  });
}

/** Shared counts toward the household; private is seen only by its owner and counts toward nothing. */
export type Visibility = "shared" | "private";

/**
 * Makes your account private or shares it with the household (owner only). A 409 `account_in_use`
 * names what still relies on it there (the emergency fund, a goal, a payoff route…). Shared totals
 * change either way, so the transaction lists and reports are read again too.
 */
export function useSetVisibility() {
  const client = useQueryClient();
  return useMutation({
    mutationFn: ({ id, visibility }: { id: string; visibility: Visibility }) =>
      apiFetch<Account>(
        `${BASE}/${id}/visibility`,
        json("PATCH", { visibility }),
      ),
    onSuccess: () =>
      Promise.all([
        invalidateAccounts(client),
        invalidateTransactionData(client),
      ]),
  });
}

/**
 * Moves your account, with its transactions and balance history, to another household you belong
 * to (not as a guest). It's gone from this one afterwards, so, like a delete, `onMoved` runs first
 * and the account's own queries are removed rather than read again.
 */
export function useMoveAccount({ onMoved }: { onMoved?: () => void } = {}) {
  const client = useQueryClient();
  return useMutation({
    mutationFn: ({ id, householdId }: { id: string; householdId: string }) =>
      apiFetch<null>(`${BASE}/${id}/move`, json("POST", { householdId })),
    onSuccess: (_data, { id }) => {
      onMoved?.();
      client.removeQueries({ queryKey: [...accountsQueryKey, id] });
      client.removeQueries({ queryKey: [...accountTransactionsQueryKey, id] });
      return Promise.all([
        invalidateAccounts(client),
        invalidateTransactionData(client),
        client.invalidateQueries({ queryKey: connectionsQueryKey }),
      ]);
    },
  });
}

// Adding a home, car, or other asset (the By type view's Property & other card).

export type CreateAsset = components["schemas"]["CreateAssetRequest"];
export type PropertyEstimate =
  components["schemas"]["PropertyEstimateResponse"];

/** Whether this install can look up a home's value from its address. */
export function useAssetOptions() {
  return useQuery({
    queryKey: [...accountsQueryKey, "asset-options"],
    queryFn: () =>
      apiFetch<components["schemas"]["AssetOptionsResponse"]>(
        "/api/v1/accounts/assets/options",
      ),
  });
}

/** Asks the server for an estimate; reads only, changes nothing. */
export function useEstimateHome() {
  return useMutation({
    mutationFn: (address: string) =>
      apiFetch<PropertyEstimate>("/api/v1/accounts/assets/estimate", {
        method: "POST",
        body: JSON.stringify({ address }),
      }),
  });
}

/** Open debt accounts, for "Link a loan". */
export function useOpenLoans() {
  return useQuery({
    queryKey: accountsQueryKey,
    queryFn: () => apiFetch<Account[]>("/api/v1/accounts"),
    // A loan can back only one open property, so loans an open account links are left out. A card
    // can't be a mortgage.
    select: (accounts) =>
      accounts.filter(
        (a) =>
          a.kind === "debt" &&
          a.debtType !== "card" &&
          a.closedOn == null &&
          !accounts.some(
            (other) => other.closedOn == null && other.linkedLoanId === a.id,
          ),
      ),
  });
}

export function useCreateAsset() {
  const client = useQueryClient();
  return useMutation({
    mutationFn: (request: CreateAsset) =>
      apiFetch<Account>("/api/v1/accounts/assets", {
        method: "POST",
        body: JSON.stringify(request),
      }),
    // Net worth keys cover the totals and the history; the accounts key covers the account list.
    // An asset counts toward net worth, so the ranks are read again too.
    onSuccess: () =>
      Promise.all([
        client.invalidateQueries({ queryKey: netWorthQueryKey }),
        client.invalidateQueries({ queryKey: accountsQueryKey }),
        client.invalidateQueries({ queryKey: ranksQueryKey }),
        client.invalidateQueries({ queryKey: planQueryKey }),
      ]),
  });
}
