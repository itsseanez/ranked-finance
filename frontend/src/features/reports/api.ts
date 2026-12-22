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
import { accountsQueryKey, reportsQueryKey } from "@/lib/query-keys";
import { toApiSearch, type ReportParams } from "@/features/reports/url-state";

export type Report = components["schemas"]["ReportResponse"];
export type RankLine = components["schemas"]["RankLineView"];
export type MerchantOption = components["schemas"]["MerchantOption"];
export type ReportAccount = components["schemas"]["AccountResponse"];
export type LayoutView = components["schemas"]["SetupView"];
type TransactionPage = components["schemas"]["TransactionPage"];

/** The four sections, as the CSV endpoint names them. */
export type ReportSection =
  "cash-flow" | "spending" | "income-spending" | "net-worth";

/** What was clicked to open a drill-down: a group, a month, or a flow (all optional). */
export type DrillTarget = {
  groupKey?: string;
  month?: string;
  flow?: "income" | "spending" | "invested";
};

const BASE = "/api/v1/reports";

/**
 * Drill-down lists sit outside `reportsQueryKey` on purpose: a category change made in an open
 * drill-down refreshes the report behind it but not the list itself, so the changed row, its
 * "Always do this" offer, and keyboard focus stay put until the panel closes.
 */
const drillQueryKey = ["report-drill"] as const;
const DRILL_PAGE_SIZE = 50;

const withQuery = (path: string, search: URLSearchParams) => {
  const query = search.toString();
  return query ? `${path}?${query}` : path;
};

/** The whole report for one period and filter. The last report stays on screen while the next loads. */
export function useReport(params: ReportParams) {
  const search = toApiSearch(params);
  return useQuery({
    queryKey: [...reportsQueryKey, "report", search.toString()],
    queryFn: () => apiFetch<Report>(withQuery(BASE, search)),
    placeholderData: keepPreviousData,
    // A bad custom range is the user's to fix; asking again won't change the answer.
    retry: false,
  });
}

/** The transactions behind one report number, in cursor pages; `next` is null at the end. */
export function useReportTransactions(
  params: ReportParams,
  target: DrillTarget,
) {
  const search = toApiSearch(params);
  if (target.groupKey) search.set("groupKey", target.groupKey);
  if (target.month) search.set("month", target.month);
  if (target.flow) search.set("flow", target.flow);
  search.set("limit", String(DRILL_PAGE_SIZE));
  return useInfiniteQuery({
    queryKey: [...drillQueryKey, search.toString()],
    initialPageParam: undefined as string | undefined,
    // Never refetched while open (not even on window focus); dropped as soon as the panel closes,
    // so opening it again, or opening another number, loads a fresh list.
    staleTime: Infinity,
    gcTime: 0,
    queryFn: ({ pageParam }) => {
      const page = new URLSearchParams(search);
      if (pageParam) page.set("cursor", pageParam);
      return apiFetch<TransactionPage>(withQuery(`${BASE}/transactions`, page));
    },
    getNextPageParam: (last) => last.next ?? undefined,
  });
}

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
export function useMerchantOptions(q: string, enabled = true) {
  const query = useDebounced(q.trim(), 250);
  return useQuery({
    queryKey: [...reportsQueryKey, "merchants", query],
    queryFn: () =>
      apiFetch<MerchantOption[]>(
        withQuery(
          `${BASE}/merchants`,
          new URLSearchParams(query ? { q: query } : {}),
        ),
      ),
    enabled,
    placeholderData: keepPreviousData,
    staleTime: 60_000,
  });
}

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
