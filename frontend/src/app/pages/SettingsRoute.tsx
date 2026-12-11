import { Navigate, useLocation } from "react-router";
import { SettingsPage } from "@/app/pages/SettingsPage";

/**
 * Old links pointed at /settings for accounts (?add=<kind>, #connection-<id>); send those to
 * /accounts. Anything else is the Settings page itself.
 */
export function SettingsRoute() {
  const { search, hash } = useLocation();
  const wantsAccounts =
    new URLSearchParams(search).has("add") || hash.startsWith("#connection-");
  if (wantsAccounts) {
    return <Navigate replace to={"/accounts" + search + hash} />;
  }
  return <SettingsPage />;
}
