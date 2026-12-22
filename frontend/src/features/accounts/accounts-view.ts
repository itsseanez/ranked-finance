import { useCallback } from "react";
import { useSearchParams } from "react-router";

/** How the Accounts page groups accounts: by type (Cash, Investments, …) or by bank login. */
export type AccountsView = "type" | "bank";

const KEY = "view";

/** By type unless asked for by bank, or linked to one account's row (`?account=<id>`), which is by bank. */
export function parseAccountsView(search: URLSearchParams): AccountsView {
  return search.get(KEY) === "bank" || search.has("account") ? "bank" : "type";
}

/** A copy of `search` with the view set; by type, the default, is left out. */
export function withAccountsView(
  search: URLSearchParams,
  view: AccountsView,
): URLSearchParams {
  const next = new URLSearchParams(search);
  next.delete(KEY);
  if (view === "bank") next.set(KEY, view);
  return next;
}

/** A copy of `search` without the one-time `?add=<kind>`, keeping everything else. */
export function withoutAdd(search: URLSearchParams): URLSearchParams {
  const next = new URLSearchParams(search);
  next.delete("add");
  return next;
}

/** The view from the URL and a setter; switching replaces the entry and keeps the scroll. */
export function useAccountsView() {
  const [search, setSearch] = useSearchParams();
  const view = parseAccountsView(search);
  const setView = useCallback(
    (next: AccountsView) =>
      setSearch((now) => withAccountsView(now, next), {
        replace: true,
        preventScrollReset: true,
      }),
    [setSearch],
  );
  return [view, setView] as const;
}
