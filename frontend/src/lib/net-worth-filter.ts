import { useCallback } from "react";
import { useSearchParams } from "react-router";

/** The account type groups, in the server's order (`/api/v1/net-worth` groups). */
export const accountGroupKeys = [
  "cash",
  "investments",
  "credit_cards",
  "loans",
  "property",
] as const;

/** Which groups count as assets and which as debts (the accounts panel's Assets and Debts tabs). */
export const assetGroupKeys: readonly string[] = [
  "cash",
  "investments",
  "property",
];
export const liabilityGroupKeys: readonly string[] = ["credit_cards", "loans"];

const KEY = "type";

/** The type filter in the URL (`?type=loans`): a known group key, or null for all accounts. */
export function parseAccountsFilter(search: URLSearchParams): string | null {
  const value = search.get(KEY);
  return value && (accountGroupKeys as readonly string[]).includes(value)
    ? value
    : null;
}

/** A copy of `search` with the filter set; all accounts, the default, is left out. */
export function withAccountsFilter(
  search: URLSearchParams,
  group: string | null,
): URLSearchParams {
  const next = new URLSearchParams(search);
  if (group === null) next.delete(KEY);
  else next.set(KEY, group);
  return next;
}

/** A copy of `search` without the one-time `?add=<kind>`, keeping everything else. */
export function withoutAdd(search: URLSearchParams): URLSearchParams {
  const next = new URLSearchParams(search);
  next.delete("add");
  return next;
}

/** The filter from the URL and a setter; changing it replaces the entry and keeps the scroll. */
export function useAccountsFilter() {
  const [search, setSearch] = useSearchParams();
  const group = parseAccountsFilter(search);
  const setGroup = useCallback(
    (next: string | null) =>
      setSearch((now) => withAccountsFilter(now, next), {
        replace: true,
        preventScrollReset: true,
      }),
    [setSearch],
  );
  return [group, setGroup] as const;
}
