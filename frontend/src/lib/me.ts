import { useQuery } from "@tanstack/react-query";
import { apiFetch } from "@/lib/api-client";
import type { components } from "@/lib/api-schema";

export type Me = components["schemas"]["MeResponse"];

export const meQueryKey = ["me"] as const;

/** The signed-in user. A 401 here means "not signed in". */
export function useMe() {
  return useQuery({
    queryKey: meQueryKey,
    queryFn: () => apiFetch<Me>("/api/v1/me"),
  });
}

export type HouseholdMembership = components["schemas"]["HouseholdMembership"];

/**
 * The households you can move an account to: your others where you're an admin or member (a guest
 * can't bring accounts), never the current one.
 */
export const moveTargets = (me: Me | undefined): HouseholdMembership[] =>
  (me?.households ?? []).filter(
    (h) =>
      h.id !== me?.household?.id && (h.role === "admin" || h.role === "member"),
  );
