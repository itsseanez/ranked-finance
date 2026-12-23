import type { ReactNode } from "react";
import { NoHouseholdPage } from "@/features/households/NoHouseholdPage";
import { useMe } from "@/lib/me";

/**
 * Inside RequireAuth: renders the app only for a person who is in a household. Someone with none
 * sees NoHouseholdPage instead, at any address; a 409 `no_household` refetches `me`, which lands
 * here.
 */
export function RequireHousehold({ children }: { children: ReactNode }) {
  const me = useMe();
  if (me.data && !me.data.household) return <NoHouseholdPage />;
  return children;
}
