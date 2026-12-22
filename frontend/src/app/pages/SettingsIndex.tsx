import { Navigate, useLocation } from "react-router";
import { SettingsSections } from "@/app/pages/SettingsLayout";
import { text } from "@/app/pages/text";
import { PageTitle } from "@/components/PageTitle";
import { useMediaQuery } from "@/lib/use-media-query";

/**
 * Where `/settings` itself goes. Old links first, on any screen: `?add=<kind>` goes on to Settings,
 * Accounts (which opens the pop-up), and a `#connection-<id>` or `#institutions` anchor to Settings,
 * Institutions with the same hash. Otherwise desktop opens Accounts (the list is in the side panel)
 * and a phone shows the section list as the page.
 */
export function SettingsIndex() {
  const isDesktop = useMediaQuery("(min-width: 900px)");
  const { search, hash } = useLocation();
  const add = new URLSearchParams(search).get("add");
  if (hash.startsWith("#connection-") || hash === "#institutions")
    return <Navigate replace to={`/settings/institutions${hash}`} />;
  if (add !== null)
    return (
      <Navigate
        replace
        to={`/settings/accounts?${new URLSearchParams({ add })}`}
      />
    );
  if (isDesktop) return <Navigate replace to="/settings/accounts" />;
  return (
    <div className="mx-auto max-w-[720px]">
      <PageTitle>{text.settings.title}</PageTitle>
      <div className="-mx-3 mt-4">
        <SettingsSections />
      </div>
    </div>
  );
}
