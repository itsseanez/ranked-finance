import { Navigate, useLocation } from "react-router";

/**
 * Where an old `/accounts` link now lives (the Accounts page became the side panel and Settings,
 * Accounts on Dec 22, 2026):
 * - `?account=<id>` is that account's own page;
 * - `?view=bank` and `#connection-<id>` are bank logins, in Settings, Institutions (the hash only
 *   when an id is given);
 * - anything else, `?type=` included, is Settings, Accounts. `?add=<kind>` goes along, and that page
 *   opens the pop-up once and drops it.
 */
function accountsRedirectFor(search: string, hash: string): string {
  const params = new URLSearchParams(search);
  const account = params.get("account");
  if (account) return `/accounts/${encodeURIComponent(account)}`;
  if (hash.startsWith("#connection-")) return `/settings/institutions${hash}`;
  if (params.get("view") === "bank") return "/settings/institutions";
  const add = params.get("add");
  return add === null
    ? "/settings/accounts"
    : `/settings/accounts?${new URLSearchParams({ add })}`;
}

/** The `/accounts` route: forwards an old link to its new place. */
export function AccountsRedirect() {
  const { search, hash } = useLocation();
  return <Navigate replace to={accountsRedirectFor(search, hash)} />;
}
