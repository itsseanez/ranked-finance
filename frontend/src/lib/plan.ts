import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { apiFetch } from "@/lib/api-client";
import type { components } from "@/lib/api-schema";
import {
  accountsQueryKey,
  incomeSourcesQueryKey,
  planQueryKey,
  ranksQueryKey,
} from "@/lib/query-keys";

export type PlanView = components["schemas"]["PlanResponse"];
export type PlanSection = components["schemas"]["PlanSectionView"];
export type PlanStep = components["schemas"]["PlanStepView"];

export type GoalRequest = components["schemas"]["GoalRequest"];
export type GoalUpdate = components["schemas"]["GoalUpdateRequest"];
type Account = components["schemas"]["AccountResponse"];

export type IncomeSources = components["schemas"]["IncomeSourcesResponse"];
export type IncomeSource = components["schemas"]["IncomeSourceView"];
export type IncomeProposal = components["schemas"]["IncomeProposalView"];
export type IncomeSourceRequest = components["schemas"]["IncomeSourceRequest"];
export type IncomeSourceUpdate =
  components["schemas"]["IncomeSourceUpdateRequest"];
export type IncomeSummary = components["schemas"]["IncomeSummaryItem"];
export type ExtraPay = components["schemas"]["ExtraPayView"];
export type WorkMore = components["schemas"]["WorkMoreView"];
export type WorkMoreDate = components["schemas"]["WorkMoreDateView"];
export type SpendingGuardView = components["schemas"]["SpendingGuardView"];
export type CategoryAmountView = components["schemas"]["CategoryAmountView"];
export type CategorySpendView = components["schemas"]["CategorySpendView"];
export type AfterEventTargetView =
  components["schemas"]["AfterEventTargetView"];
export type GoalOptionsView = components["schemas"]["GoalOptionsView"];
export type LaterDateOptionView = components["schemas"]["LaterDateOptionView"];
export type SmallerGoalOptionView =
  components["schemas"]["SmallerGoalOptionView"];
export type SpendLessOptionView = components["schemas"]["SpendLessOptionView"];
export type ExtraShiftsOptionView =
  components["schemas"]["ExtraShiftsOptionView"];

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

/** The household's income sources, and the ones its recent deposits suggest. */
export function useIncomeSources() {
  return useQuery({
    queryKey: incomeSourcesQueryKey,
    queryFn: () => apiFetch<IncomeSources>(`${BASE}/income-sources`),
  });
}

/**
 * Income decides what is free for the plan, so its dates and the ranks' dates change with it. The
 * plan's key is matched exactly: as a prefix it would read the income sources a second time.
 */
function useInvalidateIncome() {
  const client = useQueryClient();
  return () =>
    Promise.all([
      client.invalidateQueries({ queryKey: incomeSourcesQueryKey }),
      client.invalidateQueries({ queryKey: planQueryKey, exact: true }),
      client.invalidateQueries({ queryKey: ranksQueryKey }),
    ]);
}

export function useCreateIncomeSource() {
  const invalidate = useInvalidateIncome();
  return useMutation({
    mutationFn: (source: IncomeSourceRequest) =>
      apiFetch<{ id: string }>(`${BASE}/income-sources`, {
        method: "POST",
        body: JSON.stringify(source),
      }),
    onSettled: invalidate,
  });
}

/** Changes a source's fields; a missing field stays as it is, and the `clear…` flags unset one. */
export function useUpdateIncomeSource() {
  const invalidate = useInvalidateIncome();
  return useMutation({
    mutationFn: ({ id, ...update }: IncomeSourceUpdate & { id: string }) =>
      apiFetch<void>(`${BASE}/income-sources/${id}`, {
        method: "PATCH",
        body: JSON.stringify(update),
      }),
    onSettled: invalidate,
  });
}

export function useDeleteIncomeSource() {
  const invalidate = useInvalidateIncome();
  return useMutation({
    mutationFn: (id: string) =>
      apiFetch<void>(`${BASE}/income-sources/${id}`, { method: "DELETE" }),
    onSettled: invalidate,
  });
}

/** Stops suggesting these deposits. The plan's numbers don't change, so only the list is read again. */
export function useDismissIncomeProposal() {
  const client = useQueryClient();
  return useMutation({
    mutationFn: (matchKey: string) =>
      apiFetch<void>(`${BASE}/income-sources/proposals/dismiss`, {
        method: "POST",
        body: JSON.stringify({ matchKey }),
      }),
    onSettled: () =>
      client.invalidateQueries({ queryKey: incomeSourcesQueryKey }),
  });
}

/** Accounts pay can land in: open, shared, and not a debt (the server's rule). */
export function useIncomeAccounts() {
  return useQuery({
    queryKey: accountsQueryKey,
    queryFn: () => apiFetch<Account[]>("/api/v1/accounts"),
    select: (accounts) =>
      accounts.filter(
        (a) =>
          a.kind !== "debt" && a.closedOn == null && a.visibility !== "private",
      ),
  });
}

/** The route's step with this id, for the parts of the plan that point at one. */
export function findPlanStep(
  plan: PlanView,
  stepId: string | null | undefined,
): PlanStep | undefined {
  if (!stepId) return undefined;
  return (plan.route ?? [])
    .flatMap((section) => section.steps ?? [])
    .find((step) => step.id === stepId);
}

/**
 * A goal move, both ways: as the page shows it (`gap`, a route gap's key, and `at`, its place in
 * that gap) and as the server stores it (`afterRank`, null = before every rank, and `index` within
 * that stored gap). Build one with `goalMove`.
 */
export type GoalMove = {
  id: string;
  afterRank: string | null;
  index: number;
  gap: string;
  at: number;
};

/**
 * Moves a goal to a gap and place. The page shows the move at once and puts it back if the server
 * refuses it.
 */
export function useMoveGoal() {
  const client = useQueryClient();
  const invalidate = useInvalidatePlan();
  return useMutation({
    mutationFn: ({ id, afterRank, index }: GoalMove) =>
      apiFetch<void>(`${BASE}/goals/${id}/position`, {
        method: "PUT",
        body: JSON.stringify({ afterRank, index }),
      }),
    onMutate: async ({ id, gap, at }) => {
      await client.cancelQueries({ queryKey: planQueryKey });
      const previous = client.getQueryData<PlanView>(planQueryKey);
      if (previous)
        client.setQueryData(
          planQueryKey,
          moveGoalInPlan(previous, id, gap, at),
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
 * One place on the route: "spend less than you bring in", a rank section, or a goal gap. `key` is
 * stable across renders and is the gap's drop-target id; only a gap takes a goal.
 */
export type RouteSlot =
  | { kind: "cash_flow"; key: "cash_flow"; section: PlanSection }
  | { kind: "rank"; key: string; section: PlanSection }
  | { kind: "gap"; key: string; afterRank: string | null; steps: PlanStep[] };

/** A gap's key on the route: "gap:gold", or "gap:start" before every rank. */
export const gapKey = (afterRank: string | null) =>
  `gap:${afterRank ?? "start"}`;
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
 * sends them, after "spend less than you bring in" when the plan has it: nothing goes above that,
 * so it comes before the first gap.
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
  // A gap key is a drop-target id and a React key, so each one appears once; a second gap with the
  // same key adds its goals to the first.
  const pushGap = (afterRank: string | null, steps: PlanStep[] = []) => {
    const existing = slots.find(
      (s): s is Extract<RouteSlot, { kind: "gap" }> =>
        s.kind === "gap" && s.key === gapKey(afterRank),
    );
    if (existing) existing.steps.push(...steps);
    else slots.push(gap(afterRank, [...steps]));
  };
  let i = 0;
  if (route[i]?.kind === "cash_flow") {
    slots.push({ kind: "cash_flow", key: "cash_flow", section: route[i] });
    i++;
  }
  // A recovery section's rank shares the leading gap, so it gets no gap of its own.
  while (route[i]?.kind === "rank" && route[i].recovery) {
    slots.push(rank(route[i]));
    i++;
  }
  // A gap that isn't after its own rank section is the leading one.
  if (route[i]?.kind === "goals") {
    pushGap(route[i].afterRank ?? null, route[i].steps ?? []);
    i++;
  } else {
    pushGap(reached.at(-1) ?? null);
  }
  for (; i < route.length; i++) {
    const section = route[i];
    if (section.kind === "goals") {
      pushGap(section.afterRank ?? null, section.steps ?? []);
      continue;
    }
    slots.push(rank(section));
    const next = route[i + 1];
    if (!(next?.kind === "goals" && next.afterRank === section.rank))
      pushGap(section.rank ?? null);
  }
  return slots;
}

const goalGaps = (slots: RouteSlot[]) =>
  slots.filter(
    (s): s is Extract<RouteSlot, { kind: "gap" }> => s.kind === "gap",
  );

/**
 * The move that puts a goal at place `at` of the route gap `gapKey` (a gap the route doesn't have
 * is the leading one).
 *
 * The leading gap merges several stored gaps (before every rank, then each reached rank's, in
 * ladder order), and the server places a goal within one stored gap. So the goal takes the stored
 * gap of the goal it lands in front of, at that goal's place there; at the end, the last goal's
 * stored gap, one after it; in an empty gap, the gap itself.
 */
export function goalMove(
  plan: PlanView,
  id: string,
  gapKey: string,
  at: number,
): GoalMove {
  const gaps = goalGaps(routeSlots(plan));
  const gap = gaps.find((g) => g.key === gapKey) ?? gaps[0];
  const rest = gap.steps.filter((s) => s.id !== id);
  const k = Math.max(0, Math.min(at, rest.length));
  const storedGap = (step: PlanStep) => step.goalAfterRank ?? null;
  const storedIndex = (i: number) =>
    rest.slice(0, i).filter((s) => storedGap(s) === storedGap(rest[i])).length;
  const shown = { id, gap: gap.key, at: k };
  if (k < rest.length)
    return { ...shown, afterRank: storedGap(rest[k]), index: storedIndex(k) };
  if (rest.length > 0) {
    const last = rest.length - 1;
    return {
      ...shown,
      afterRank: storedGap(rest[last]),
      index: storedIndex(last) + 1,
    };
  }
  return { ...shown, afterRank: gap.afterRank, index: 0 };
}

/**
 * The plan with one goal moved to place `index` of the route gap `gapKey`, for showing a move
 * before the server answers. A gap the route doesn't have is the leading one.
 */
export function moveGoalInPlan(
  plan: PlanView,
  goalId: string,
  gapKey: string,
  index: number,
): PlanView {
  const slots = routeSlots(plan).map((s) =>
    s.kind === "gap" ? { ...s, steps: [...s.steps] } : s,
  );
  const gaps = goalGaps(slots);
  const from = gaps.find((g) => g.steps.some((s) => s.id === goalId));
  if (!from) return plan;
  const at = from.steps.findIndex((s) => s.id === goalId);
  const [goal] = from.steps.splice(at, 1);
  const to = gaps.find((g) => g.key === gapKey) ?? gaps[0];
  to.steps.splice(Math.max(0, Math.min(index, to.steps.length)), 0, goal);
  return {
    ...plan,
    route: slots.flatMap((s): PlanSection[] =>
      s.kind !== "gap"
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
