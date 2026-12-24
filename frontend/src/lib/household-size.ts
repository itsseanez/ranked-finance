import { useQuery } from "@tanstack/react-query";
import { apiFetch } from "@/lib/api-client";
import type { components } from "@/lib/api-schema";

type HouseholdDetails = components["schemas"]["HouseholdDetailsResponse"];

/**
 * Whether the current household is one person: true or false once known, null while it loads (false
 * if it can't be read, so a page isn't held up). Counts people of any role; pending invites aren't people yet. Shares the
 * households feature's query (same key), so it costs no extra request there.
 */
export function useIsOnePerson(): boolean | null {
  const household = useQuery({
    queryKey: ["household"],
    queryFn: () => apiFetch<HouseholdDetails>("/api/v1/household"),
  });
  if (household.isError) return false;
  const people = household.data?.people;
  return people ? people.length === 1 : null;
}
