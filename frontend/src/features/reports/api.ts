import { useEffect, useState } from "react";
import {
  keepPreviousData,
  useInfiniteQuery,
  useMutation,
  useQuery,
  useQueryClient,
} from "@tanstack/react-query";
import { apiFetch } from "@/lib/api-client";
import type { components } from "@/lib/api-schema";
import {
  accountsQueryKey,
  reportDrillQueryKey,
  reportsQueryKey,
} from "@/lib/query-keys";
import {
  toApiSearch,
  type ReportParams,
  type ReportScope,
} from "@/features/reports/url-state";

export type Report = components["schemas"]["ReportResponse"];
export type RankLine = components["schemas"]["RankLineView"];
export type MerchantOption = components["schemas"]["MerchantOption"];
export type ReportAccount = components["schemas"]["AccountResponse"];
export type LayoutView = components["schemas"]["SetupView"];
export type TagReport = components["schemas"]["TagReportResponse"];
export type RecapsList = components["schemas"]["RecapsListResponse"];
export type MonthlyRecap = components["schemas"]["MonthlyRecapResponse"];
export type YearlyRecap = components["schemas"]["YearlyRecapResponse"];
export type ReportTransactionPage =
  components["schemas"]["ReportTransactionPage"];
export type ReportTransactionSummary =
  components["schemas"]["TransactionSummary"];

/** The sections, as the CSV endpoint names them. */
export type ReportSection =
  "cash-flow" | "spending" | "income" | "income-spending" | "net-worth";

/**
 * What was clicked to open a drill-down or narrow the list: a group or a flow, and `noMerchant`
 * for income with no payer (the server's `noMerchant=true`).
 */
export type DrillTarget = {
  groupKey?: string;
  flow?: "income" | "spending" | "income_spending" | "invested" | "cash_flow";
  noMerchant?: boolean;
};

const BASE = "/api/v1/reports";

const DRILL_PAGE_SIZE = 50;

const withQuery = (path: string, search: URLSearchParams) => {
  const query = search.toString();
  return query ? `${path}?${query}` : path;
};

/** The whole report for one period and filter. The last report stays on screen while the next loads. */
export function useReport(params: ReportParams, enabled = true) {
  const search = toApiSearch(params);
  return useQuery({
    queryKey: [...reportsQueryKey, "report", search.toString()],
    queryFn: () => apiFetch<Report>(withQuery(BASE, search)),
    placeholderData: keepPreviousData,
    enabled,
    // A bad custom range is the user's to fix; asking again won't change the answer.
    retry: false,
  });
}

export function transactionSearch(params: ReportParams, target: DrillTarget) {
  const search = toApiSearch(params);
  if (target.groupKey) search.set("groupKey", target.groupKey);
  if (target.flow) search.set("flow", target.flow);
  if (target.noMerchant) search.set("noMerchant", "true");
  return search;
}

/** The transactions behind one report tab or chart click, in cursor pages; `next` is null at the end. */
export function useReportTransactions(
  params: ReportParams,
  target: DrillTarget,
  enabled = true,
) {
  const search = transactionSearch(params, target);
  search.set("limit", String(DRILL_PAGE_SIZE));
  return useInfiniteQuery({
    queryKey: [...reportDrillQueryKey, search.toString()],
    initialPageParam: undefined as string | undefined,
    enabled,
    // Never refetched while open (not even on window focus); dropped when the list switches away,
    // so changing period, filters, tab, or narrowing loads a fresh list while edited rows stay put.
    staleTime: Infinity,
    gcTime: 0,
    queryFn: ({ pageParam }) => {
      const page = new URLSearchParams(search);
      if (pageParam) page.set("cursor", pageParam);
      return apiFetch<ReportTransactionPage>(
        withQuery(`${BASE}/transactions`, page),
      );
    },
    getNextPageParam: (last) => last.next ?? undefined,
  });
}

/** Aggregate figures for the listed transactions, keyed under `reportsQueryKey` so category edits refresh it. */
export function useReportSummary(
  params: ReportParams,
  target: DrillTarget,
  enabled = true,
) {
  const search = transactionSearch(params, target);
  return useQuery({
    queryKey: [...reportsQueryKey, "summary", search.toString()],
    queryFn: () =>
      apiFetch<ReportTransactionSummary>(
        withQuery(`${BASE}/transactions/summary`, search),
      ),
    placeholderData: keepPreviousData,
    enabled,
  });
}

/** One tag's page: its totals, months, and breakdowns, in one scope. */
export function useTagReport(id: string, scope: ReportScope, enabled = true) {
  return useQuery({
    queryKey: [...reportsQueryKey, "tag", id, scope],
    queryFn: () => apiFetch<TagReport>(tagReportPath(id, scope)),
    // Switching scope keeps the numbers on screen; another tag starts afresh.
    placeholderData: (previous, query) =>
      query?.queryKey[2] === id ? previous : undefined,
    enabled,
    retry: false,
  });
}

const tagReportPath = (id: string, scope: ReportScope, suffix = "") =>
  withQuery(
    `${BASE}/tags/${encodeURIComponent(id)}${suffix}`,
    new URLSearchParams({ scope }),
  );

/** The CSV download for a tag's page. */
export const tagReportCsvUrl = (id: string, scope: ReportScope): string =>
  tagReportPath(id, scope, ".csv");

const recapPath = (scope: ReportScope, path = "") =>
  withQuery(`${BASE}/recaps${path}`, new URLSearchParams({ scope }));
const monthlyPath = (month: string, suffix = "") =>
  `/monthly/${encodeURIComponent(month)}${suffix}`;
const yearlyPath = (year: string, suffix = "") =>
  `/yearly/${encodeURIComponent(year)}${suffix}`;

/** One recap request. Switching scope keeps the numbers on screen; another period starts afresh. */
function useRecap<T>(path: string, scope: ReportScope, enabled: boolean) {
  return useQuery({
    queryKey: [...reportsQueryKey, "recaps", path, scope],
    queryFn: () => apiFetch<T>(recapPath(scope, path)),
    placeholderData: (previous, query) =>
      query?.queryKey[reportsQueryKey.length + 1] === path
        ? previous
        : undefined,
    enabled,
    // A month that isn't over yet is refused; asking again won't change the answer.
    retry: false,
  });
}

/** The years and months with a recap, newest first. */
export const useRecapsList = (scope: ReportScope, enabled = true) =>
  useRecap<RecapsList>("", scope, enabled);

/** One complete month ("2026-11") looked back on. */
export const useMonthlyRecap = (
  month: string,
  scope: ReportScope,
  enabled = true,
) => useRecap<MonthlyRecap>(monthlyPath(month), scope, enabled);

/** One year looked back on; the current one runs to today. */
export const useYearlyRecap = (
  year: string,
  scope: ReportScope,
  enabled = true,
) => useRecap<YearlyRecap>(yearlyPath(year), scope, enabled);

export const monthlyRecapCsvUrl = (month: string, scope: ReportScope): string =>
  recapPath(scope, monthlyPath(month, ".csv"));
export const yearlyRecapCsvUrl = (year: string, scope: ReportScope): string =>
  recapPath(scope, yearlyPath(year, ".csv"));

/** Waits until typing pauses before a value is used. */
function useDebounced<T>(value: T, ms: number): T {
  const [debounced, setDebounced] = useState(value);
  useEffect(() => {
    const timer = setTimeout(() => setDebounced(value), ms);
    return () => clearTimeout(timer);
  }, [value, ms]);
  return debounced;
}

/** Merchants matching what was typed (the most used ones when blank), for the merchant filter. */
export function useMerchantOptions(
  q: string,
  scope: ReportScope,
  enabled = true,
) {
  const query = useDebounced(q.trim(), 250);
  return useQuery({
    queryKey: [...reportsQueryKey, "merchants", scope, query],
    queryFn: () =>
      apiFetch<MerchantOption[]>(
        withQuery(
          `${BASE}/merchants`,
          new URLSearchParams(query ? { scope, q: query } : { scope }),
        ),
      ),
    enabled,
    placeholderData: keepPreviousData,
    staleTime: 60_000,
  });
}

/**
 * The accounts a scope's filter offers. Household counts shared accounts only, so a private account
 * would filter to nothing there; Just me counts the accounts the viewer owns (private or shared).
 */
export const accountsInScope = (
  accounts: ReportAccount[],
  scope: ReportScope,
): ReportAccount[] =>
  accounts.filter((a) =>
    scope === "me" ? a.ownedByYou === true : a.visibility !== "private",
  );

/**
 * The account list, for the account filter. Same request and key as the Accounts page, so the two
 * share one cache entry (features don't import each other).
 */
export function useAccountOptions() {
  return useQuery({
    queryKey: accountsQueryKey,
    queryFn: () => apiFetch<ReportAccount[]>("/api/v1/accounts"),
  });
}

/** The CSV download for one section, with the page's period and filters. */
export function reportCsvUrl(
  section: ReportSection,
  params: ReportParams,
): string {
  return withQuery(`${BASE}/${section}.csv`, toApiSearch(params));
}

const layoutQueryKey = [...reportsQueryKey, "layout"] as const;

/** Your own section order, hidden sections, and views (the default when you never changed it). */
export function useReportLayout() {
  return useQuery({
    queryKey: layoutQueryKey,
    queryFn: () => apiFetch<LayoutView>(`${BASE}/layout`),
    // Edits are held on the page; a refetch must not reshuffle it under the user's hands.
    refetchOnWindowFocus: false,
  });
}

/** Saves your layout, and puts it in the cache so the page knows what the server has. */
export function useSaveReportLayout() {
  const client = useQueryClient();
  return useMutation({
    mutationFn: (setup: NonNullable<LayoutView["setup"]>) =>
      apiFetch<null>(`${BASE}/layout`, {
        method: "PUT",
        body: JSON.stringify({ setup }),
      }),
    onSuccess: (_, setup) =>
      client.setQueryData<LayoutView>(layoutQueryKey, (old) => ({
        ...old,
        setup,
      })),
  });
}

export type SavedSummary = components["schemas"]["SavedSummary"];
export type SavedDetail = components["schemas"]["SavedDetail"];
type Setup = NonNullable<LayoutView["setup"]>;

const savedQueryKey = [...reportsQueryKey, "saved"] as const;
const savedDetailKey = (id: string) => [...savedQueryKey, "detail", id];

/** Your saved reports, by name. */
export function useSavedReports(enabled = true) {
  return useQuery({
    queryKey: savedQueryKey,
    queryFn: () => apiFetch<SavedSummary[]>(`${BASE}/saved`),
    enabled,
  });
}

/** One saved report's setup, reconciled by the server, for opening it. */
export function savedReportQuery(id: string) {
  return {
    queryKey: savedDetailKey(id),
    queryFn: () =>
      apiFetch<SavedDetail>(`${BASE}/saved/${encodeURIComponent(id)}`),
    // The page compares against what is stored; a refetch must not move that under the user.
    refetchOnWindowFocus: false,
    retry: false,
  };
}

export function useSavedReport(id: string | null) {
  return useQuery({ ...savedReportQuery(id ?? ""), enabled: id !== null });
}

/**
 * After a save, the cache holds what the server now stores (it was valid, so reconciling leaves it
 * as sent), and the menu's list reloads.
 */
function useRemember() {
  const client = useQueryClient();
  return (summary: SavedSummary, setup?: Setup) => {
    if (summary.id)
      client.setQueryData<SavedDetail>(savedDetailKey(summary.id), (old) => ({
        ...old,
        id: summary.id,
        name: summary.name,
        setup: setup ?? old?.setup,
        droppedFilters: setup ? 0 : old?.droppedFilters,
      }));
    return client.invalidateQueries({ queryKey: savedQueryKey, exact: true });
  };
}

export function useCreateSavedReport() {
  const remember = useRemember();
  return useMutation({
    mutationFn: (body: { name: string; setup: Setup }) =>
      apiFetch<SavedSummary>(`${BASE}/saved`, {
        method: "POST",
        body: JSON.stringify(body),
      }),
    onSuccess: (summary, { setup }) => remember(summary, setup),
  });
}

/** Changes a saved report's name, its setup, or both. */
export function useUpdateSavedReport() {
  const remember = useRemember();
  return useMutation({
    mutationFn: ({
      id,
      ...body
    }: {
      id: string;
      name?: string;
      setup?: Setup;
    }) =>
      apiFetch<SavedSummary>(`${BASE}/saved/${encodeURIComponent(id)}`, {
        method: "PUT",
        body: JSON.stringify(body),
      }),
    onSuccess: (summary, { setup }) => remember(summary, setup),
  });
}

export function useDeleteSavedReport() {
  const client = useQueryClient();
  return useMutation({
    mutationFn: (id: string) =>
      apiFetch<null>(`${BASE}/saved/${encodeURIComponent(id)}`, {
        method: "DELETE",
      }),
    // The deleted report's detail stays cached until it ages out: removing it while the page
    // still shows it would refetch it and flash a "not found".
    onSuccess: () =>
      client.invalidateQueries({ queryKey: savedQueryKey, exact: true }),
  });
}
