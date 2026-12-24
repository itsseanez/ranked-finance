import { useQuery } from "@tanstack/react-query";
import { apiFetch } from "@/lib/api-client";
import type { components } from "@/lib/api-schema";

type HouseholdDetails = components["schemas"]["HouseholdDetailsResponse"];

/**
 * Whether the current household is one person (any role; pending invites don't count): null while
 * it loads, false if it can't be read, so a page isn't held up. Shares the households feature's
 * query key and function.
 */
export function useIsOnePerson(): boolean | null {
  const household = useQuery({
    queryKey: ["household"],
    queryFn: () => apiFetch<HouseholdDetails>("/api/v1/household"),
    // A failure falls back to "not alone" at once instead of holding the report through retries.
    retry: false,
  });
  if (household.isError) return false;
  const people = household.data?.people;
  return people ? people.length === 1 : null;
}
