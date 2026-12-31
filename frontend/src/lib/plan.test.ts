import { describe, expect, it } from "vitest";
import {
  goalMove,
  moveGoalInPlan,
  routeSlots,
  type PlanSection,
  type PlanStep,
  type PlanView,
} from "@/lib/plan";

const goal = (id: string, goalAfterRank?: string): PlanStep => ({
  id,
  kind: "goal",
  action: "goal",
  goalAfterRank,
});
const step = (rank: string, recovery?: string): PlanStep => ({
  id: `${rank}:x`,
  kind: "rank",
  rank,
  recovery,
});

const plan: PlanView = {
  reached: ["iron", "bronze"],
  route: [
    {
      kind: "rank",
      rank: "bronze",
      recovery: true,
      steps: [step("bronze", "keeps")],
    },
    { kind: "rank", rank: "silver", steps: [step("silver")] },
    { kind: "goals", afterRank: "silver", steps: [goal("g1"), goal("g2")] },
    { kind: "rank", rank: "gold", steps: [] },
  ],
};

describe("routeSlots", () => {
  it("addsTheEmptyGapsBetweenRanks", () => {
    expect(routeSlots(plan).map((s) => s.key)).toEqual([
      "rank:bronze", // recovery leads, with no gap of its own
      "gap:bronze", // the leading gap, after the highest reached rank
      "rank:silver",
      "gap:silver",
      "rank:gold",
      "gap:gold",
    ]);
  });

  it("showsEachLeadingGoalOnceAfterARecoverySectionWithNoTaggedStep", () => {
    // A stale linked account puts Bronze at risk with its step done, so no step is tagged.
    const atRisk: PlanView = {
      reached: ["iron", "silver"],
      route: [
        { kind: "rank", rank: "bronze", recovery: true, steps: [] },
        { kind: "goals", afterRank: "silver", steps: [goal("g1")] },
        { kind: "rank", rank: "gold", steps: [step("gold")] },
      ],
    };
    const slots = routeSlots(atRisk);
    expect(slots.map((s) => s.key)).toEqual([
      "rank:bronze",
      "gap:silver",
      "rank:gold",
      "gap:gold",
    ]);
    const goalIds = slots.flatMap((s) =>
      s.kind === "gap" ? s.steps.map((g) => g.id) : [],
    );
    expect(goalIds).toEqual(["g1"]);
  });

  it("startsWithTheGapBeforeEveryRankWhenNoneIsReached", () => {
    const fresh: PlanView = {
      reached: [],
      route: [{ kind: "rank", rank: "iron", steps: [step("iron")] }],
    };
    expect(routeSlots(fresh).map((s) => s.key)).toEqual([
      "gap:start",
      "rank:iron",
      "gap:iron",
    ]);
  });
});

const cashFlow: PlanSection = {
  kind: "cash_flow",
  steps: [
    { id: "cash_flow:x", kind: "cash_flow", action: "spend_less_than_income" },
  ],
};

describe("with spending above income", () => {
  const blocked: PlanView = {
    ...plan,
    route: [cashFlow, ...(plan.route ?? [])],
  };
  const keys = (view: PlanView) => routeSlots(view).map((s) => s.key);

  it("cashFlowLeadsEvenRecoveryAndIsNoGap", () => {
    expect(routeSlots(blocked)[0]).toEqual({
      kind: "cash_flow",
      key: "cash_flow",
      section: cashFlow,
    });
    expect(keys(blocked)).toEqual(["cash_flow", ...keys(plan)]);
  });

  it("cashFlowLeadsTheGoalsBeforeEveryRank", () => {
    const fresh: PlanView = {
      reached: [],
      route: [
        cashFlow,
        { kind: "goals", steps: [goal("g1")] },
        { kind: "rank", rank: "iron", steps: [step("iron")] },
      ],
    };
    expect(keys(fresh)).toEqual([
      "cash_flow",
      "gap:start",
      "rank:iron",
      "gap:iron",
    ]);
  });

  it("aGoalMovedToTheTopStaysBelowCashFlow", () => {
    // "cash_flow" isn't a gap, so even a move aimed at it lands in the first one.
    for (const target of ["gap:bronze", "cash_flow"]) {
      const move = goalMove(blocked, "g2", target, 0);
      expect(move).toMatchObject({ gap: "gap:bronze", at: 0 });
      const moved = moveGoalInPlan(blocked, "g2", move.gap, move.at);
      expect(moved.route?.[0]).toBe(cashFlow);
      expect(moved.route?.map((s) => s.kind)).toEqual([
        "cash_flow",
        "rank", // recovery
        "goals",
        "rank",
        "goals",
        "rank",
      ]);
      expect(moved.route?.[2].steps?.map((s) => s.id)).toEqual(["g2"]);
    }
  });
});

describe("moveGoalInPlan", () => {
  it("movesIntoAnEmptyGapAndDropsTheEmptiedOne", () => {
    const one: PlanView = {
      ...plan,
      route: [
        { kind: "rank", rank: "silver", steps: [step("silver")] },
        { kind: "goals", afterRank: "silver", steps: [goal("g1")] },
        { kind: "rank", rank: "gold", steps: [] },
      ],
    };
    const moved = moveGoalInPlan(one, "g1", "gap:gold", 0);
    expect(moved.route).toEqual([
      { kind: "rank", rank: "silver", steps: [step("silver")] },
      { kind: "rank", rank: "gold", steps: [] },
      { kind: "goals", afterRank: "gold", steps: [goal("g1")] },
    ]);
  });

  it("reordersWithinAGap", () => {
    const moved = moveGoalInPlan(plan, "g1", "gap:silver", 1);
    expect(moved.route?.[2].steps?.map((s) => s.id)).toEqual(["g2", "g1"]);
  });
});

describe("goalMove", () => {
  // The first gap merges stored gaps: before every rank first, then reached ranks' in ladder order.
  const merged = (...steps: PlanStep[]): PlanView => ({
    reached: ["iron", "bronze", "silver", "gold", "platinum"],
    route: [
      { kind: "goals", afterRank: "platinum", steps },
      { kind: "rank", rank: "diamond", steps: [step("diamond")] },
    ],
  });

  it("moveUpInAMergedGapSendsTheNeighboursStoredGap", () => {
    const plan = merged(goal("x", "gold"), goal("y", "platinum"));
    expect(goalMove(plan, "y", "gap:platinum", 0)).toMatchObject({
      afterRank: "gold",
      index: 0,
    });
  });

  it("moveDownPastTheLastOfAStoredGapLandsAfterIt", () => {
    // [A(null), B(null), C(silver)]: A down one place must end after B, not after C.
    const plan = merged(goal("a"), goal("b"), goal("c", "silver"));
    const move = goalMove(plan, "a", "gap:platinum", 1);
    expect(move).toMatchObject({ afterRank: "silver", index: 0 });
    // The server puts A first in silver's gap, which sorts after every goal stored before every rank.
    expect(
      moveGoalInPlan(plan, "a", move.gap, move.at).route?.[0].steps?.map(
        (s) => s.id,
      ),
    ).toEqual(["b", "a", "c"]);
  });

  it("theEndOfAGapFollowsTheLastGoal", () => {
    const plan = merged(goal("a"), goal("b"), goal("c", "silver"));
    expect(goalMove(plan, "a", "gap:start", 99)).toMatchObject({
      gap: "gap:platinum",
      at: 2,
      afterRank: "silver",
      index: 1,
    });
  });

  it("anEmptyGapUsesItsOwnRank", () => {
    const plan = merged(goal("a"));
    expect(goalMove(plan, "a", "gap:diamond", 0)).toMatchObject({
      afterRank: "diamond",
      index: 0,
    });
  });
});
