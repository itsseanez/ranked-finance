import { useQuery } from "@tanstack/react-query";
import { apiFetch } from "@/lib/api-client";
import type { components } from "@/lib/api-schema";

export type HouseholdPerson = components["schemas"]["PersonResponse"];
type HouseholdDetails = components["schemas"]["HouseholdDetailsResponse"];

/** Shares the households feature's query key and function. */
const useHouseholdDetails = () =>
  useQuery({
    queryKey: ["household"],
    queryFn: () => apiFetch<HouseholdDetails>("/api/v1/household"),
    // A failure falls back at once (see each hook) instead of holding a page through retries.
    retry: false,
  });

/**
 * Whether the current household is one person (any role; pending invites don't count): null while
 * it loads, false if it can't be read, so a page isn't held up.
 */
export function useIsOnePerson(): boolean | null {
  const household = useHouseholdDetails();
  if (household.isError) return false;
  const people = household.data?.people;
  return people ? people.length === 1 : null;
}

/** The household's people, for naming who something belongs to: none while it loads or on failure. */
export function useHouseholdPeople(): {
  people: HouseholdPerson[];
  isError: boolean;
} {
  const household = useHouseholdDetails();
  return { people: household.data?.people ?? [], isError: household.isError };
}
