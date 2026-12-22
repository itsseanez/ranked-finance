import {
  useInfiniteQuery,
  useMutation,
  useQuery,
  useQueryClient,
  type QueryClient,
} from "@tanstack/react-query";
import { apiFetch } from "@/lib/api-client";
import type { components } from "@/lib/api-schema";
import {
  accountHealthQueryKey,
  accountsQueryKey,
  accountTransactionsQueryKey,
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
type NetWorth = components["schemas"]["NetWorthResponse"];
export type NetWorthGroup = components["schemas"]["NetWorthGroup"];
export type NetWorthAccount = components["schemas"]["NetWorthAccount"];

const BASE = "/api/v1/accounts";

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

export function useAccounts() {
  return useQuery({
    queryKey: accountsQueryKey,
    queryFn: () => apiFetch<Account[]>(BASE),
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
 * The live net worth (Home reads the same key, so the two share one request), for "part of your
 * $X net worth" and the account's group.
 */
export function useNetWorthSummary() {
  return useQuery({
    queryKey: netWorthQueryKey,
    queryFn: () => apiFetch<NetWorth>("/api/v1/net-worth"),
  });
}

/** Cursor pages of one account's transactions, newest first; a new search starts from the top. */
export function useAccountTransactions(id: string, q: string) {
  return useInfiniteQuery({
    queryKey: [...accountTransactionsQueryKey, id, q],
    initialPageParam: undefined as string | undefined,
    queryFn: ({ pageParam }) => {
      const params = new URLSearchParams();
      if (pageParam) params.set("cursor", pageParam);
      if (q) params.set("q", q);
      return apiFetch<AccountTransactionPage>(
        `${BASE}/${id}/transactions?${params}`,
      );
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

export function useDeleteAccount() {
  return useAccountMutation((id: string) =>
    apiFetch<null>(`${BASE}/${id}`, { method: "DELETE" }),
  );
}

/**
 * The backend's DuplicateAccountMatcher.normalize: strip, collapse inner whitespace, lowercase.
 * Java's \s (without the Unicode flag) is only these six characters, so the class is spelled out.
 */
export function normalizeInstitution(value: string | null | undefined): string {
  if (value == null) return "";
  return value
    .trim()
    .replace(/[ \t\n\v\f\r]+/g, " ")
    .toLowerCase();
}

export type AccountGroup = {
  /** Stable React key: the normalized institution, or the account id when there's none. */
  key: string;
  /** The institution as the first account spells it, or the account's name. */
  title: string;
  /** True when the card is titled with the account's own name (no institution). */
  titledByAccount: boolean;
  /** Set when the card is one bank connection's: its accounts, whatever their institution. */
  connectionId?: string;
  accounts: Account[];
};

const isClosed = (account: Account) => account.closedOn != null;

/**
 * One card per bank connection, and one per institution for the other accounts (grouped the way
 * the backend matches duplicates); an account with no institution gets its own card. Closed
 * accounts sort last, inside a card and across cards.
 */
export function groupAccounts(accounts: Account[]): AccountGroup[] {
  const groups = new Map<string, AccountGroup>();
  for (const account of accounts) {
    const institution = normalizeInstitution(account.institutionName);
    const key = account.connectionId
      ? `connection:${account.connectionId}`
      : institution === ""
        ? `account:${account.id}`
        : institution;
    const group = groups.get(key);
    if (group) {
      group.accounts.push(account);
    } else {
      groups.set(key, {
        key,
        title:
          institution === ""
            ? (account.name ?? "")
            : (account.institutionName ?? "").trim(),
        titledByAccount: institution === "",
        connectionId: account.connectionId,
        accounts: [account],
      });
    }
  }
  const byName = (a: string, b: string) =>
    a.localeCompare(b, undefined, { sensitivity: "base" });
  const result = [...groups.values()];
  for (const group of result) {
    group.accounts.sort(
      (a, b) =>
        Number(isClosed(a)) - Number(isClosed(b)) ||
        byName(a.name ?? "", b.name ?? ""),
    );
  }
  const allClosed = (group: AccountGroup) => group.accounts.every(isClosed);
  return result.sort(
    (a, b) =>
      Number(allClosed(a)) - Number(allClosed(b)) || byName(a.title, b.title),
  );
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
