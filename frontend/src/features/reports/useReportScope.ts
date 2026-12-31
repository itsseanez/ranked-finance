import { useSearchParams } from "react-router";
import {
  rememberedScope,
  rememberScope,
  scopeOf,
  type ReportScope,
} from "@/features/reports/url-state";
import { useCanEdit } from "@/lib/can-edit";
import { useIsOnePerson } from "@/lib/household-size";
import { useMe } from "@/lib/me";

/**
 * Whose accounts a page under Reports covers (a tag's page, the recaps), by the same rules as
 * Reports: guests see the household only, a household of one is always Just me, and anyone else gets
 * the address's scope or the last one they picked. Until `ready` the page waits, rather than ask for
 * a scope it may have to drop.
 */
export function useReportScope() {
  const [search, setSearch] = useSearchParams();
  const canEdit = useCanEdit();
  const roleKnown = useMe().data?.role !== undefined;
  const alone = useIsOnePerson();
  const scope: ReportScope = !canEdit
    ? "household"
    : alone
      ? "me"
      : (scopeOf(search.get("scope")) ?? rememberedScope());
  const showSwitch = canEdit && alone === false;
  const setScope = (next: ReportScope) => {
    rememberScope(next);
    setSearch(
      (now) => {
        const params = new URLSearchParams(now);
        params.set("scope", next);
        return params;
      },
      { replace: true, preventScrollReset: true },
    );
  };
  /** A link to another page under Reports that keeps this scope, written out only when needed. */
  const withScope = (path: string) =>
    showSwitch && (scope === "me" || scope !== rememberedScope())
      ? `${path}${path.includes("?") ? "&" : "?"}scope=${scope}`
      : path;
  return {
    scope,
    setScope,
    ready: roleKnown && !(canEdit && alone === null),
    showSwitch,
    alone,
    withScope,
  };
}
