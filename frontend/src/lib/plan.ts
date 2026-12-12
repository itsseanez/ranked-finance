import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { apiFetch } from "@/lib/api-client";
import type { components } from "@/lib/api-schema";
import { planQueryKey, ranksQueryKey } from "@/lib/query-keys";

export type PlanView = components["schemas"]["PlanResponse"];
export type PlanSection = components["schemas"]["PlanSectionView"];
export type PlanStep = components["schemas"]["PlanStepView"];

export type PayoffOrder = "highest_apr" | "smallest_balance";
export type LoanRoute = "pay_off" | "build_cover";

const BASE = "/api/v1/plan";

export function usePlan() {
  return useQuery({
    queryKey: planQueryKey,
    queryFn: () => apiFetch<PlanView>(BASE),
  });
}

/** A plan choice changes the steps and their dates, and the ranks page shows those dates. */
function useInvalidatePlan() {
  const client = useQueryClient();
  return () =>
    Promise.all([
      client.invalidateQueries({ queryKey: planQueryKey }),
      client.invalidateQueries({ queryKey: ranksQueryKey }),
    ]);
}

/** Highest APR first or smallest balance first, for every debt step. */
export function useSetPayoffOrder() {
  const invalidate = useInvalidatePlan();
  return useMutation({
    mutationFn: (payoffOrder: PayoffOrder) =>
      apiFetch<void>(`${BASE}/payoff-order`, {
        method: "PUT",
        body: JSON.stringify({ payoffOrder }),
      }),
    onSettled: invalidate,
  });
}

/** Pay off a low-rate loan, or build the emergency fund up to cover it. */
export function useSetLoanRoute() {
  const invalidate = useInvalidatePlan();
  return useMutation({
    mutationFn: ({
      accountId,
      route,
    }: {
      accountId: string;
      route: LoanRoute;
    }) =>
      apiFetch<void>(`${BASE}/loans/${accountId}/route`, {
        method: "PUT",
        body: JSON.stringify({ route }),
      }),
    onSettled: invalidate,
  });
}

const orderedRanks = new Set(["silver", "platinum"]);
const debtActions = new Set(["pay_off_debt", "build_cover"]);

/** Silver and Platinum put their debts in the payoff order; it matters with two or more. */
export const offersPayoffOrder = (section: PlanSection) =>
  orderedRanks.has(section.rank ?? "") &&
  (section.steps ?? []).filter((s) => debtActions.has(s.action ?? "")).length >=
    2;
