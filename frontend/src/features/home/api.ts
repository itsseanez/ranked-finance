import {
  keepPreviousData,
  useMutation,
  useQuery,
  useQueryClient,
} from "@tanstack/react-query";
import { apiFetch } from "@/lib/api-client";
import type { components } from "@/lib/api-schema";
import {
  accountsQueryKey,
  netWorthQueryKey,
  planQueryKey,
  ranksQueryKey,
} from "@/lib/query-keys";

export type NetWorth = components["schemas"]["NetWorthResponse"];
export type NetWorthGroup = components["schemas"]["NetWorthGroup"];
export type NetWorthAccount = components["schemas"]["NetWorthAccount"];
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

export type CreateAsset = components["schemas"]["CreateAssetRequest"];
export type PropertyEstimate =
  components["schemas"]["PropertyEstimateResponse"];
type AccountSummary = components["schemas"]["AccountResponse"];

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
    queryFn: () => apiFetch<AccountSummary[]>("/api/v1/accounts"),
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
      apiFetch<AccountSummary>("/api/v1/accounts/assets", {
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
