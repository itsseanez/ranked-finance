import { keepPreviousData, useQuery } from "@tanstack/react-query";
import { useEffect, useState } from "react";
import { barText, commandText } from "@/app/command-bar/text";
import {
  matchCommands,
  rank,
  type CommandContext,
} from "@/app/command-bar/commands";
import type { ParsedInput, Suggestion } from "@/app/command-bar/parse";
import { settingsGroups } from "@/app/pages/settings-sections";
import { navItems } from "@/app/shell/nav";
import { shellText } from "@/app/shell/text";
import { useAccounts } from "@/features/accounts/api";
import { useSavedReports } from "@/features/reports/api";
import { rememberedScope } from "@/features/reports/url-state";
import { apiFetch } from "@/lib/api-client";
import type { components } from "@/lib/api-schema";
import { useCategories } from "@/lib/categories";
import { useMe } from "@/lib/me";

export type TransactionHit = components["schemas"]["TransactionHit"];
type SearchResult = components["schemas"]["TransactionSearchResult"];
type MerchantOption = components["schemas"]["MerchantOption"];

/** A row in the bar: a suggestion, plus what the row shows beside its label and what Enter needs. */
export type ResultItem = Suggestion & {
  /** Muted text after the label (an account's mask, a command's expected word). */
  detail?: string;
  /** A command row's description, right-aligned. */
  description?: string;
  /** The purchase a transaction row shows. */
  hit?: TransactionHit;
};

export type ResultGroup = { title: string; items: ResultItem[] };

export type CommandResults = {
  groups: ResultGroup[];
  loading: boolean;
  failed: boolean;
  /** Plain text's purchase search, which can still be loading (or have failed) beside other rows. */
  purchases?: { loading: boolean; failed: boolean };
  reportsLink: { merchantKey: string; merchantName: string } | null;
};

const DEBOUNCE_MS = 150;
/** Rows per group when plain text searches everything at once. */
const PER_GROUP = 5;
/** Rows when a command narrows the search to one kind. */
const PER_LIST = 8;
const MIN_SEARCH = 2;

/** Waits until typing pauses before a value is used. */
function useDebounced<T>(value: T, ms: number): T {
  const [debounced, setDebounced] = useState(value);
  useEffect(() => {
    const timer = setTimeout(() => setDebounced(value), ms);
    return () => clearTimeout(timer);
  }, [value, ms]);
  return debounced;
}

/**
 * Purchases matching `q`, from the server (only it knows which accounts this person may see). One
 * query per search text: an older answer arriving late lands in its own cache entry, never on screen,
 * and its request is aborted once nothing watches it.
 */
function usePurchases(q: string, enabled: boolean) {
  const typed = q.trim();
  const debounced = useDebounced(typed, DEBOUNCE_MS);
  const on = enabled && debounced.length >= MIN_SEARCH;
  const query = useQuery({
    queryKey: ["command-bar", "purchases", debounced],
    queryFn: ({ signal }) =>
      apiFetch<SearchResult>(
        `/api/v1/search/transactions?${new URLSearchParams({ q: debounced, limit: String(PER_LIST) })}`,
        { signal },
      ),
    enabled: on,
    placeholderData: keepPreviousData,
    staleTime: 30_000,
  });
  const settled = typed === debounced && !query.isFetching;
  // keepPreviousData keeps the last search's answer while the next one loads; those rows are for
  // other text, so they never show (Enter would open a purchase from the older search).
  const current = typed === debounced && !query.isPlaceholderData;
  return {
    hits: on && current ? (query.data?.hits ?? []) : [],
    merchant:
      on && settled && query.data?.merchantKey && query.data.merchantName
        ? {
            merchantKey: query.data.merchantKey,
            merchantName: query.data.merchantName,
          }
        : null,
    loading:
      enabled && typed.length >= MIN_SEARCH && (!settled || query.isPending),
    failed: on && query.isError,
  };
}

/**
 * Merchants for /merchant and plain text, from Reports' merchant list (the server's, so nothing
 * private leaks). Like purchases, an older search's merchants never show while the next loads.
 */
function useMerchants(q: string, enabled: boolean, canEdit: boolean) {
  const typed = q.trim();
  const debounced = useDebounced(typed, DEBOUNCE_MS);
  // The scope Reports would open in; guests own no accounts and see the household only.
  const scope = canEdit ? rememberedScope() : "household";
  const query = useQuery({
    queryKey: ["command-bar", "merchants", scope, debounced],
    queryFn: ({ signal }) =>
      apiFetch<MerchantOption[]>(
        `/api/v1/reports/merchants?${new URLSearchParams(debounced ? { scope, q: debounced } : { scope })}`,
        { signal },
      ),
    enabled,
    placeholderData: keepPreviousData,
    staleTime: 60_000,
  });
  const current = typed === debounced && !query.isPlaceholderData;
  return {
    merchants: enabled && current ? (query.data ?? []) : [],
    loading: enabled && (typed !== debounced || query.isFetching),
    failed: enabled && query.isError,
  };
}

/** Every page /go can open: the main nav, Notifications, Settings, and each Settings section. */
const pages: ResultItem[] = [
  ...navItems.map((n) => ({ to: n.to, label: n.label })),
  { to: "/notifications", label: shellText.notifications },
  { to: "/settings", label: shellText.settings },
  ...settingsGroups
    .flatMap((g) => g.sections)
    .map((s) => ({ to: s.to, label: barText.settingsSection(s.label) })),
].map(({ to, label }) => ({ kind: "page", id: to, label }));

const themes: ResultItem[] = (["light", "dark", "system"] as const).map(
  (id) => ({ kind: "theme", id, label: barText.themes[id] }),
);

const addKinds: ResultItem[] = (["account", "bank", "asset"] as const).map(
  (id) => ({ kind: "addKind", id, label: barText.addKinds[id] }),
);

const byLabel = (item: ResultItem) => item.label;
const top = (items: ResultItem[], q: string, n: number) =>
  rank(items, q.trim(), byLabel).slice(0, n);

/**
 * Accounts by name, then those whose bank's name matches (prefix before substring in each), so
 * "chase" finds "Everyday Checking" at Chase. An account with no bank matches by name only.
 */
function rankAccounts(
  items: (ResultItem & { institution?: string })[],
  q: string,
  n: number,
) {
  const byName = rank(items, q.trim(), byLabel);
  const named = new Set(byName);
  const byBank = rank(
    items.filter((a) => !named.has(a) && a.institution),
    q.trim(),
    (a) => a.institution ?? "",
  );
  return [...byName, ...byBank].slice(0, n);
}

const merchantItem = (m: MerchantOption): ResultItem => ({
  kind: "merchant",
  id: m.merchantKey ?? "",
  label: m.merchant ?? "",
});

const hitItem = (hit: TransactionHit): ResultItem => ({
  kind: "transaction",
  id: hit.id ?? "",
  label: hit.merchantName || hit.description || "",
  hit,
});

/**
 * What the bar lists for what was typed. Commands, pages, accounts, saved reports, categories, and
 * households come from data already loaded (fetched the first time the bar is used, `active`);
 * purchases and merchants come from the server, debounced.
 */
export function useCommandResults(
  parsed: ParsedInput,
  ctx: CommandContext,
  active = true,
): CommandResults {
  const me = useMe().data;
  const command = parsed.kind === "command" ? parsed.command : null;
  const arg = parsed.kind === "command" ? parsed.arg : "";
  const text = parsed.kind === "text" ? parsed.text : "";
  const canEdit = ctx.role === "admin" || ctx.role === "member";

  const accountsQuery = useAccounts(active);
  const savedQuery = useSavedReports(active);
  // Plain text searches merchants and categories too, once it's long enough to be worth asking.
  const textSearch = parsed.kind === "text" && text.trim().length >= MIN_SEARCH;
  const categoriesQuery = useCategories(
    active && (command === "category" || textSearch),
  );
  const purchases = usePurchases(
    command === "transactions" ? arg : text,
    active && (command === "transactions" || parsed.kind === "text"),
  );
  const merchants = useMerchants(
    command === "merchant" ? arg : text,
    active && (command === "merchant" || textSearch),
    canEdit,
  );

  const accounts = (accountsQuery.data ?? []).map((a) => {
    const institution = a.institutionName?.trim() || undefined;
    const detail = [institution, a.mask ? barText.mask(a.mask) : undefined]
      .filter(Boolean)
      .join(barText.detailSeparator);
    return {
      kind: "account" as const,
      id: a.id ?? "",
      label: a.name ?? "",
      detail: detail || undefined,
      institution,
    };
  });
  // Every category a person can pick (transfers are never spending), groups and their children.
  const categories: ResultItem[] = (categoriesQuery.data ?? [])
    .filter((g) => g.kind !== "TRANSFER")
    .flatMap((g) => [
      { kind: "category" as const, id: g.key ?? "", label: g.name ?? "" },
      ...(g.categories ?? []).map((c) => ({
        kind: "category" as const,
        id: c.key ?? "",
        label: c.name ?? "",
      })),
    ]);
  const reports: ResultItem[] = (savedQuery.data ?? []).map((r) => ({
    kind: "report",
    id: r.id ?? "",
    label: r.name ?? "",
  }));

  const result = (
    groups: ResultGroup[],
    extra: Partial<CommandResults> = {},
  ): CommandResults => ({
    groups: groups.filter((g) => g.items.length > 0),
    loading: false,
    failed: false,
    reportsLink: null,
    ...extra,
  });

  if (parsed.kind === "empty") return result([]);

  if (parsed.kind === "commandPrefix") {
    return result([
      {
        title: barText.groups.commands,
        items: matchCommands(parsed.prefix, ctx).map((c) => ({
          kind: "command",
          id: c.id,
          label: c.name,
          detail: c.arg ?? undefined,
          description: c.description,
        })),
      },
    ]);
  }

  if (parsed.kind === "text") {
    return result(
      [
        { title: barText.groups.pages, items: top(pages, text, PER_GROUP) },
        {
          title: barText.groups.accounts,
          items: rankAccounts(accounts, text, PER_GROUP),
        },
        {
          title: barText.groups.merchants,
          items: textSearch
            ? merchants.merchants.slice(0, PER_GROUP).map(merchantItem)
            : [],
        },
        {
          title: barText.groups.categories,
          items: textSearch ? top(categories, text, PER_GROUP) : [],
        },
        { title: barText.groups.reports, items: top(reports, text, PER_GROUP) },
        {
          title: barText.groups.purchases,
          items: purchases.hits.slice(0, PER_GROUP).map(hitItem),
        },
      ],
      {
        loading: purchases.loading || (textSearch && merchants.loading),
        failed: purchases.failed,
        purchases: { loading: purchases.loading, failed: purchases.failed },
        reportsLink: purchases.merchant,
      },
    );
  }

  switch (parsed.command) {
    case "transactions":
      return result(
        [
          {
            title: barText.groups.purchases,
            items: purchases.hits.map(hitItem),
          },
        ],
        {
          loading: purchases.loading,
          failed: purchases.failed,
          reportsLink: purchases.merchant,
        },
      );
    case "accounts":
      return result([
        {
          title: barText.groups.accounts,
          items: rankAccounts(accounts, arg, PER_LIST),
        },
      ]);
    case "go":
      return result([
        { title: barText.groups.pages, items: top(pages, arg, PER_LIST) },
      ]);
    case "report":
      return result([
        { title: barText.groups.reports, items: top(reports, arg, PER_LIST) },
      ]);
    case "merchant":
      return result(
        [
          {
            title: barText.groups.merchants,
            items: merchants.merchants.slice(0, PER_LIST).map(merchantItem),
          },
        ],
        { loading: merchants.loading, failed: merchants.failed },
      );
    case "category":
      return result([
        {
          title: barText.groups.categories,
          items: top(categories, arg, PER_LIST),
        },
      ]);
    case "household": {
      const items: ResultItem[] = (me?.households ?? [])
        .filter((h) => h.id !== me?.household?.id)
        .map((h) => ({
          kind: "household",
          id: h.id ?? "",
          label: h.name ?? "",
        }));
      return result([
        { title: barText.groups.households, items: top(items, arg, PER_LIST) },
      ]);
    }
    case "theme":
      return result([
        { title: barText.groups.themes, items: top(themes, arg, PER_LIST) },
      ]);
    case "add":
      return result([
        { title: barText.groups.add, items: top(addKinds, arg, PER_LIST) },
      ]);
    case "review":
    case "invite":
      return result([
        {
          title: barText.groups.commands,
          items: [
            {
              kind: "command",
              id: parsed.command,
              label: `/${parsed.command}`,
              description: commandText[parsed.command].description,
            },
          ],
        },
      ]);
  }
}
