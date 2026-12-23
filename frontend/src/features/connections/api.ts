import {
  useMutation,
  useQuery,
  useQueryClient,
  type QueryClient,
} from "@tanstack/react-query";
import { apiFetch } from "@/lib/api-client";
import { invalidateTransactionData } from "@/lib/categories";
import type { components, operations } from "@/lib/api-schema";
import {
  accountsQueryKey,
  connectionsQueryKey,
  netWorthQueryKey,
  planQueryKey,
  ranksQueryKey,
} from "@/lib/query-keys";

export type Connections = components["schemas"]["ConnectionsResponse"];
export type Connection = components["schemas"]["ConnectionResponse"];
export type LinkedConnection =
  components["schemas"]["LinkedConnectionResponse"];
export type DisconnectAccounts = NonNullable<
  operations["disconnect"]["parameters"]["query"]
>["accounts"] &
  string;
export type ExchangeRequest = components["schemas"]["ExchangeRequest"];
export type SkippedAccount = components["schemas"]["SkippedAccount"];
export type LinkedAccount = components["schemas"]["AccountResponse"];
type LinkTokenResponse = components["schemas"]["LinkTokenResponse"];

/** Link update mode: fix a broken login, or pick accounts the bank has added since. */
export type LinkMode = "reconnect" | "add_accounts";

const BASE = "/api/v1/connections";
const ACCOUNTS = "/api/v1/accounts";

const json = (method: string, body: unknown): RequestInit => ({
  method,
  body: JSON.stringify(body),
});

/**
 * Linking, reconnecting, or disconnecting changes the connections, the accounts, and the health
 * line (whose key starts with "accounts", so one prefix covers both). The accounts feed the rank,
 * so the ranks are read again too.
 */
function invalidateAll(client: QueryClient) {
  return Promise.all([
    // Disconnecting with "delete" removes transactions: the review lists and every account's
    // transaction list are read again.
    invalidateTransactionData(client),
    client.invalidateQueries({ queryKey: connectionsQueryKey }),
    client.invalidateQueries({ queryKey: accountsQueryKey }),
    client.invalidateQueries({ queryKey: ranksQueryKey }),
    client.invalidateQueries({ queryKey: planQueryKey }),
    client.invalidateQueries({ queryKey: netWorthQueryKey }),
  ]);
}

export function useConnections() {
  return useQuery({
    queryKey: connectionsQueryKey,
    queryFn: () => apiFetch<Connections>(BASE),
  });
}

/** The account list, for the review dialog's rows and its "Same as…" picker. */
export function useAccountList() {
  return useQuery({
    queryKey: accountsQueryKey,
    queryFn: () => apiFetch<LinkedAccount[]>(ACCOUNTS),
  });
}

/** Whether a new bank's accounts are shared with the household (the default) or kept private. */
export type LinkVisibility = "shared" | "private";

/**
 * A Link token: for a new bank without a connection id (with the visibility its accounts will
 * have), or update mode with one.
 */
export function useCreateLinkToken() {
  return useMutation({
    mutationFn: async ({
      connectionId,
      mode,
      visibility,
    }: {
      connectionId?: string;
      mode?: LinkMode;
      visibility?: LinkVisibility;
    } = {}) => {
      const response = connectionId
        ? await apiFetch<LinkTokenResponse>(
            `${BASE}/${connectionId}/link-token`,
            json("POST", { mode }),
          )
        : await apiFetch<LinkTokenResponse>(
            `${BASE}/link-token`,
            visibility ? json("POST", { visibility }) : { method: "POST" },
          );
      return response.linkToken ?? "";
    },
  });
}

function useConnectionMutation<V, R>(mutationFn: (variables: V) => Promise<R>) {
  const client = useQueryClient();
  return useMutation({
    mutationFn,
    // Awaited, so the review dialog opens on an account list that has the new accounts.
    onSuccess: () => invalidateAll(client),
  });
}

/** Trades Link's public token for a connection, and imports its accounts. */
export function useExchange() {
  return useConnectionMutation((request: ExchangeRequest) =>
    apiFetch<LinkedConnection>(BASE, json("POST", request)),
  );
}

/** After update mode: syncs the connection and answers with the status that results. */
export function useReconnected() {
  return useConnectionMutation((id: string) =>
    apiFetch<Connection>(`${BASE}/${id}/reconnected`, { method: "POST" }),
  );
}

export function useDisconnect() {
  return useConnectionMutation(
    ({ id, accounts }: { id: string; accounts: DisconnectAccounts }) =>
      apiFetch<null>(`${BASE}/${id}?accounts=${accounts}`, {
        method: "DELETE",
      }),
  );
}

/** Confirms or changes a linked account's kind. */
export function useSetKind() {
  return useConnectionMutation(({ id, kind }: { id: string; kind: string }) =>
    apiFetch<LinkedAccount>(`${ACCOUNTS}/${id}`, json("PATCH", { kind })),
  );
}

/** "Same as" a manual account (folds the linked one into it), or null for "not the same". */
export function useSameAs() {
  return useConnectionMutation(
    ({ id, manualAccountId }: { id: string; manualAccountId: string | null }) =>
      apiFetch<LinkedAccount>(
        `${ACCOUNTS}/${id}/same-as`,
        json("POST", { manualAccountId }),
      ),
  );
}
