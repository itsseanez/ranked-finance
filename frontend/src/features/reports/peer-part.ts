import type { ReportScope } from "@/features/reports/url-state";

/**
 * Whether a peer comparison may show inside another section. Peers compare the household's shared
 * accounts, so any account, merchant, or tag filter hides them, and so does Just me (it counts your
 * own accounts) unless you're the only person and have no private accounts, where Just me is the
 * same money as the household.
 */
export function peerPartShows(view: {
  scope: ReportScope;
  alone: boolean;
  hasPrivateAccounts: boolean;
  hasFilters: boolean;
}): boolean {
  return (
    !view.hasFilters &&
    (view.scope === "household" || (view.alone && !view.hasPrivateAccounts))
  );
}
