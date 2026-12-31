import {
  useMutation,
  useQuery,
  useQueryClient,
  type InfiniteData,
  type QueryClient,
} from "@tanstack/react-query";
import { apiFetch } from "@/lib/api-client";
import type { components } from "@/lib/api-schema";
import {
  invalidateTransactionData,
  type TransactionRow,
} from "@/lib/categories";
import {
  accountTransactionsQueryKey,
  reportDrillQueryKey,
  tagsQueryKey,
} from "@/lib/query-keys";

/** A tag with how many of its transactions this person can see. */
export type Tag = components["schemas"]["TagView"];
/** A tag as it sits on a transaction. */
export type TagChipData = components["schemas"]["TagChip"];

/**
 * The colors a tag can have, in the order the picker shows them. The keys are the server's
 * (`categories/TagPalette.java`), and both lists are pinned by tests: change them together. `dot` is
 * a theme token, so it follows dark mode; the name is what a screen reader hears for a swatch.
 */
export const TAG_COLORS = [
  { key: "slate", name: "Slate", dot: "bg-tag-slate" },
  { key: "gold", name: "Gold", dot: "bg-tag-gold" },
  { key: "emerald", name: "Emerald", dot: "bg-tag-emerald" },
  { key: "teal", name: "Teal", dot: "bg-tag-teal" },
  { key: "sky", name: "Sky", dot: "bg-tag-sky" },
  { key: "blue", name: "Blue", dot: "bg-tag-blue" },
  { key: "indigo", name: "Indigo", dot: "bg-tag-indigo" },
  { key: "violet", name: "Violet", dot: "bg-tag-violet" },
  { key: "pink", name: "Pink", dot: "bg-tag-pink" },
  { key: "rose", name: "Rose", dot: "bg-tag-rose" },
  { key: "orange", name: "Orange", dot: "bg-tag-orange" },
  { key: "amber", name: "Amber", dot: "bg-tag-amber" },
] as const;

/** A color's dot class; one a newer server added falls back to the first. */
export const tagDot = (color: string | undefined): string =>
  (TAG_COLORS.find((c) => c.key === color) ?? TAG_COLORS[0]).dot;

export const tagReportPath = (id: string) =>
  `/reports/tags/${encodeURIComponent(id)}`;

/** Tag names match whatever their case, as the server's unique rule does. */
export const sameTagName = (a: string | undefined, b: string) =>
  (a ?? "").trim().toLowerCase() === b.trim().toLowerCase();

const BASE = "/api/v1/tags";

const send = <T>(path: string, method: string, body?: unknown) =>
  apiFetch<T>(path, {
    method,
    ...(body !== undefined && { body: JSON.stringify(body) }),
  });

type RowPage = { items?: TransactionRow[] };

/**
 * Changes rows inside every loaded transaction list. Report lists aren't refetched after an edit (see
 * reportDrillQueryKey), so the row's new tags are written into them.
 */
function patchRows(
  client: QueryClient,
  change: (row: TransactionRow) => TransactionRow,
) {
  for (const queryKey of [reportDrillQueryKey, accountTransactionsQueryKey])
    client.setQueriesData<InfiniteData<RowPage>>({ queryKey }, (data) =>
      data?.pages
        ? {
            ...data,
            pages: data.pages.map((page) => ({
              ...page,
              items: page.items?.map(change),
            })),
          }
        : data,
    );
}

/**
 * Tags never change a rank, the plan, or a balance, so only the tag counts, the transaction lists,
 * and the reports (tag filters, tag pages, saved reports) refresh.
 */
function invalidateTags(client: QueryClient, openReportLists = false) {
  void client.invalidateQueries({ queryKey: tagsQueryKey });
  void invalidateTransactionData(client);
  if (openReportLists)
    void client.invalidateQueries({ queryKey: reportDrillQueryKey });
}

export function useTags(enabled = true) {
  return useQuery({
    queryKey: tagsQueryKey,
    queryFn: () => apiFetch<Tag[]>(BASE),
    enabled,
  });
}

const byName = (a: { name?: string }, b: { name?: string }) =>
  (a.name ?? "").localeCompare(b.name ?? "", undefined, {
    sensitivity: "base",
  });

export function useCreateTag() {
  const client = useQueryClient();
  return useMutation({
    mutationFn: (tag: { name: string; color?: string }) =>
      send<Tag>(BASE, "POST", tag),
    onSuccess: (created) => {
      // In the list at once, so a tag made while tagging a row shows as checked.
      client.setQueryData<Tag[]>(
        tagsQueryKey,
        (tags) => tags && [...tags, created].sort(byName),
      );
    },
    onSettled: () => void client.invalidateQueries({ queryKey: tagsQueryKey }),
  });
}

/** Renames or recolors a tag. */
export function useUpdateTag() {
  const client = useQueryClient();
  return useMutation({
    mutationFn: ({
      id,
      ...change
    }: {
      id: string;
      name?: string;
      color?: string;
    }) => send<Tag>(`${BASE}/${id}`, "PATCH", change),
    onSettled: () => invalidateTags(client, true),
  });
}

export function useDeleteTag() {
  const client = useQueryClient();
  return useMutation({
    mutationFn: (id: string) => send<null>(`${BASE}/${id}`, "DELETE"),
    onSettled: () => invalidateTags(client, true),
  });
}

/** Moves everything tagged `id` to `targetTagId`, then deletes `id`. */
export function useMergeTag() {
  const client = useQueryClient();
  return useMutation({
    mutationFn: ({ id, targetTagId }: { id: string; targetTagId: string }) =>
      send<Tag>(`${BASE}/${id}/merge`, "POST", { targetTagId }),
    onSettled: () => invalidateTags(client, true),
  });
}

/**
 * Replaces one transaction's tags. `alwaysForMerchant` also adds them to the merchant's rule, and to
 * its other transactions.
 */
export function useSetTransactionTags(transactionId: string) {
  const client = useQueryClient();
  return useMutation({
    // One at a time per transaction: each request holds the whole set, so the last must win.
    scope: { id: `transaction-tags-${transactionId}` },
    mutationFn: ({
      tagIds,
      alwaysForMerchant = false,
    }: {
      tagIds: string[];
      alwaysForMerchant?: boolean;
    }) =>
      send<TransactionRow>(
        `/api/v1/transactions/${transactionId}/tags`,
        "PUT",
        {
          tagIds,
          alwaysForMerchant,
        },
      ),
    onSuccess: (updated) =>
      patchRows(client, (row) =>
        row.id === transactionId ? { ...row, tags: updated.tags } : row,
      ),
    // A rule tags other rows too, so then the open report list reloads.
    onSettled: (_, __, { alwaysForMerchant }) =>
      invalidateTags(client, alwaysForMerchant),
  });
}

/** Adds or removes one tag on many transactions. */
export function useBulkTransactionTags() {
  const client = useQueryClient();
  return useMutation({
    mutationFn: ({
      transactionIds,
      add,
      remove,
    }: {
      transactionIds: string[];
      add?: TagChipData;
      remove?: TagChipData;
    }) =>
      send<null>("/api/v1/transactions/tags", "POST", {
        transactionIds,
        addTagIds: add?.id ? [add.id] : [],
        removeTagIds: remove?.id ? [remove.id] : [],
      }),
    onSuccess: (_, { transactionIds, add, remove }) => {
      const changed = new Set(transactionIds);
      patchRows(client, (row) => {
        if (!row.id || !changed.has(row.id)) return row;
        const kept = (row.tags ?? []).filter(
          (tag) => tag.id !== add?.id && tag.id !== remove?.id,
        );
        return { ...row, tags: add ? [...kept, add].sort(byName) : kept };
      });
    },
    onSettled: () => invalidateTags(client),
  });
}
