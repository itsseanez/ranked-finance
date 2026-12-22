import { Navigate, useLocation } from "react-router";
import { SettingsPage } from "@/app/pages/SettingsPage";

/**
 * Old links pointed at /settings for adding accounts (?add=<kind>); send those to /accounts.
 * Anything else, including a #connection-<id> anchor, is the Settings page itself.
 */
export function SettingsRoute() {
  const { search, hash } = useLocation();
  if (new URLSearchParams(search).has("add")) {
    return <Navigate replace to={"/accounts" + search + hash} />;
  }
  return <SettingsPage />;
}
