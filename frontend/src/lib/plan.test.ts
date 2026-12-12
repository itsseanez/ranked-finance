import { describe, expect, it } from "vitest";
import {
  moveGoalInPlan,
  routeSlots,
  type PlanStep,
  type PlanView,
} from "@/lib/plan";

const goal = (id: string): PlanStep => ({ id, kind: "goal", action: "goal" });
const step = (rank: string, recovery?: string): PlanStep => ({
  id: `${rank}:x`,
  kind: "rank",
  rank,
  recovery,
});

const plan: PlanView = {
  reached: ["iron", "bronze"],
  route: [
    { kind: "rank", rank: "bronze", steps: [step("bronze", "keeps")] },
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
    const moved = moveGoalInPlan(one, "g1", { afterRank: "gold", index: 0 });
    expect(moved.route).toEqual([
      { kind: "rank", rank: "silver", steps: [step("silver")] },
      { kind: "rank", rank: "gold", steps: [] },
      { kind: "goals", afterRank: "gold", steps: [goal("g1")] },
    ]);
  });

  it("reordersWithinAGap", () => {
    const moved = moveGoalInPlan(plan, "g1", { afterRank: "silver", index: 1 });
    expect(moved.route?.[2].steps?.map((s) => s.id)).toEqual(["g2", "g1"]);
  });
});
