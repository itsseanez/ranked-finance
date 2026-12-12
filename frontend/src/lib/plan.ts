import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { apiFetch } from "@/lib/api-client";
import type { components } from "@/lib/api-schema";
import {
  accountsQueryKey,
  planQueryKey,
  ranksQueryKey,
} from "@/lib/query-keys";

export type PlanView = components["schemas"]["PlanResponse"];
export type PlanSection = components["schemas"]["PlanSectionView"];
export type PlanStep = components["schemas"]["PlanStepView"];

export type GoalRequest = components["schemas"]["GoalRequest"];
export type GoalUpdate = components["schemas"]["GoalUpdateRequest"];
type Account = components["schemas"]["AccountResponse"];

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

/** Open accounts a goal can be kept in: not a debt and not the emergency fund (the server's rule). */
export function useGoalAccounts() {
  return useQuery({
    queryKey: accountsQueryKey,
    queryFn: () => apiFetch<Account[]>("/api/v1/accounts"),
    select: (accounts) =>
      accounts.filter(
        (a) => a.kind !== "debt" && !a.emergencyFund && a.closedOn == null,
      ),
  });
}

/** A new goal goes to the end of its gap. */
export function useCreateGoal() {
  const invalidate = useInvalidatePlan();
  return useMutation({
    mutationFn: (goal: GoalRequest) =>
      apiFetch<{ id: string }>(`${BASE}/goals`, {
        method: "POST",
        body: JSON.stringify(goal),
      }),
    onSettled: invalidate,
  });
}

/** Changes a goal's fields; a missing field stays as it is. */
export function useUpdateGoal() {
  const invalidate = useInvalidatePlan();
  return useMutation({
    mutationFn: ({ id, ...update }: GoalUpdate & { id: string }) =>
      apiFetch<void>(`${BASE}/goals/${id}`, {
        method: "PATCH",
        body: JSON.stringify(update),
      }),
    onSettled: invalidate,
  });
}

export function useDeleteGoal() {
  const invalidate = useInvalidatePlan();
  return useMutation({
    mutationFn: (id: string) =>
      apiFetch<void>(`${BASE}/goals/${id}`, { method: "DELETE" }),
    onSettled: invalidate,
  });
}

/** Where a goal goes: a gap (null = before every rank) and its place in that gap. */
export type GoalPosition = { afterRank: string | null; index: number };

/**
 * Moves a goal to a gap and place. The page shows the move at once and puts it back if the server
 * refuses it.
 */
export function useMoveGoal() {
  const client = useQueryClient();
  const invalidate = useInvalidatePlan();
  return useMutation({
    mutationFn: ({ id, afterRank, index }: GoalPosition & { id: string }) =>
      apiFetch<void>(`${BASE}/goals/${id}/position`, {
        method: "PUT",
        body: JSON.stringify({ afterRank, index }),
      }),
    onMutate: async ({ id, afterRank, index }) => {
      await client.cancelQueries({ queryKey: planQueryKey });
      const previous = client.getQueryData<PlanView>(planQueryKey);
      if (previous)
        client.setQueryData(
          planQueryKey,
          moveGoalInPlan(previous, id, { afterRank, index }),
        );
      return { previous };
    },
    onError: (_error, _move, context) => {
      if (context?.previous)
        client.setQueryData(planQueryKey, context.previous);
    },
    onSettled: invalidate,
  });
}

/**
 * One place on the route: a rank section, or a goal gap. `key` is stable across renders and is the
 * gap's drop-target id.
 */
export type RouteSlot =
  | { kind: "rank"; key: string; section: PlanSection }
  | { kind: "gap"; key: string; afterRank: string | null; steps: PlanStep[] };

const gapKey = (afterRank: string | null) => `gap:${afterRank ?? "start"}`;
const gap = (afterRank: string | null, steps: PlanStep[] = []): RouteSlot => ({
  kind: "gap",
  key: gapKey(afterRank),
  afterRank,
  steps,
});

/**
 * The route with every goal gap in it, empty ones too. The API sends only gaps that hold goals; a
 * goal can also be moved into the gap before the first unfinished rank (after the highest reached
 * rank, or before every rank) or after any rank still to do. Recovery sections lead, as the API
 * sends them.
 */
export function routeSlots(plan: PlanView): RouteSlot[] {
  const route = plan.route ?? [];
  const reached = plan.reached ?? [];
  const slots: RouteSlot[] = [];
  const rank = (section: PlanSection): RouteSlot => ({
    kind: "rank",
    key: `rank:${section.rank}`,
    section,
  });
  let i = 0;
  // A recovery section's rank shares the leading gap, so it gets no gap of its own.
  while (
    route[i]?.kind === "rank" &&
    (route[i].steps ?? []).some((s) => s.recovery)
  ) {
    slots.push(rank(route[i]));
    i++;
  }
  // A gap that isn't after its own rank section is the leading one.
  if (route[i]?.kind === "goals") {
    slots.push(gap(route[i].afterRank ?? null, route[i].steps ?? []));
    i++;
  } else {
    slots.push(gap(reached.at(-1) ?? null));
  }
  for (; i < route.length; i++) {
    const section = route[i];
    if (section.kind === "goals") {
      slots.push(gap(section.afterRank ?? null, section.steps ?? []));
      continue;
    }
    slots.push(rank(section));
    const next = route[i + 1];
    if (!(next?.kind === "goals" && next.afterRank === section.rank))
      slots.push(gap(section.rank ?? null));
  }
  return slots;
}

/**
 * The plan with one goal moved, for showing a move before the server answers. A gap the route
 * doesn't have (before every rank once a rank is reached, or a reached rank's) is the leading gap.
 */
export function moveGoalInPlan(
  plan: PlanView,
  goalId: string,
  { afterRank, index }: GoalPosition,
): PlanView {
  const slots = routeSlots(plan).map((s) =>
    s.kind === "gap" ? { ...s, steps: [...s.steps] } : s,
  );
  const gaps = slots.filter((s) => s.kind === "gap");
  const from = gaps.find((g) => g.steps.some((s) => s.id === goalId));
  if (!from) return plan;
  const at = from.steps.findIndex((s) => s.id === goalId);
  const [goal] = from.steps.splice(at, 1);
  const to = gaps.find((g) => g.afterRank === afterRank) ?? gaps[0];
  to.steps.splice(Math.max(0, Math.min(index, to.steps.length)), 0, goal);
  return {
    ...plan,
    route: slots.flatMap((s): PlanSection[] =>
      s.kind === "rank"
        ? [s.section]
        : s.steps.length > 0
          ? [
              {
                kind: "goals",
                afterRank: s.afterRank ?? undefined,
                steps: s.steps,
              },
            ]
          : [],
    ),
  };
}

const orderedRanks = new Set(["silver", "platinum"]);
const debtActions = new Set(["pay_off_debt", "build_cover"]);

/** Silver and Platinum put their debts in the payoff order; it matters with two or more. */
export const offersPayoffOrder = (section: PlanSection) =>
  orderedRanks.has(section.rank ?? "") &&
  (section.steps ?? []).filter((s) => debtActions.has(s.action ?? "")).length >=
    2;
