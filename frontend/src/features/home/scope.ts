import { useCallback } from "react";
import { useSearchParams } from "react-router";
import {
  rememberedScope,
  rememberScope,
  scopeOf,
  type ViewScope,
} from "@/lib/view-scope";

const SCOPE_KEY = "scope";
const STORAGE_KEY = "home-scope";

/**
 * Home's Household | Just me, kept like Reports': `?scope=` in the URL, else the one last picked
 * in this browser. Guests own no accounts and the server refuses them Just me, so for a guest
 * (`canChoose` false) it is always Household, whatever the link or this browser says.
 */
export function useHomeScope(canChoose: boolean) {
  const [search, setSearch] = useSearchParams();
  const asked = scopeOf(search.get(SCOPE_KEY)) ?? rememberedScope(STORAGE_KEY);
  const scope: ViewScope = canChoose ? asked : "household";
  const setScope = useCallback(
    (next: ViewScope) => {
      rememberScope(STORAGE_KEY, next);
      // Household is the default and now the remembered one, so the link leaves it out.
      setSearch(
        (now) => {
          const updated = new URLSearchParams(now);
          if (next === "me") updated.set(SCOPE_KEY, next);
          else updated.delete(SCOPE_KEY);
          return updated;
        },
        { replace: true, preventScrollReset: true },
      );
    },
    [setSearch],
  );
  return [scope, setScope] as const;
}
