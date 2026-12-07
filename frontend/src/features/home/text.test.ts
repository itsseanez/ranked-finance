import { describe, expect, it } from "vitest";
import { text } from "@/features/home/text";
import type { RankView, RanksView } from "@/lib/ranks";

const diamond: RankView = { key: "diamond", name: "Diamond", state: "reached" };
const gold: RankView = {
  key: "gold",
  name: "Gold",
  state: "in_progress",
  progress: {
    kind: "target",
    current: "8400.00",
    target: "10000.00",
    percent: 84,
  },
};
const view = (over: Partial<RanksView>): RanksView => ({
  currency: "USD",
  ladder: [
    { key: "iron", name: "Iron", state: "reached" },
    { key: "silver", name: "Silver", state: "reached" },
    gold,
  ],
  ...over,
});

describe("at-risk wording", () => {
  it("leadsWithTheMoneyFix", () => {
    const risk = {
      rank: "diamond",
      daysLeft: 11,
      shortfall: {
        kind: "target",
        current: "99600.00",
        target: "100000.00",
        percent: 99,
      },
    };
    expect(text.ranks.fix(risk, diamond, "USD")).toBe(
      "$400 more keeps Diamond",
    );
    expect(text.ranks.daysToRecover(11)).toBe("11 days to recover");
    expect(text.ranks.daysToRecover(1)).toBe("1 day to recover");
  });

  it("leadsWithThePayoffFixForRemaining", () => {
    const risk = {
      rank: "diamond",
      daysLeft: 3,
      shortfall: { kind: "remaining", count: 1, amount: "1200.00" },
    };
    expect(text.ranks.fix(risk, diamond, "USD")).toBe(
      "Paying off $1,200 keeps Diamond",
    );
  });

  it("neverBlamesTheUser", () => {
    const risk = { rank: "diamond", daysLeft: 2 };
    const all = [
      text.ranks.fix(risk, diamond, "USD"),
      text.ranks.atRiskHeadline("Diamond", 2),
      text.ranks.daysToRecover(2),
      text.ranks.requirement(gold, "USD"),
      text.ranks.goal(gold, "USD"),
      ...Object.values(text.ranks.states),
    ].join(" ");
    expect(all).not.toMatch(/lost|failed|unrealistic/i);
  });
});

describe("headline", () => {
  it("saysUnrankedForANewUser", () => {
    const v = view({
      rank: undefined,
      ladder: [
        {
          key: "iron",
          name: "Iron",
          state: "in_progress",
          progress: { kind: "none" },
        },
      ],
    });
    expect(text.ranks.headlineFor(v)).toBe("Unranked · next: Iron");
  });

  it("showsThePercentToTheNextRank", () => {
    expect(text.ranks.headlineFor(view({ rank: "silver" }))).toBe(
      "Silver · 84% to Gold",
    );
  });

  it("showsTheReasonInsteadOfZeroPercent", () => {
    const platinum: RankView = {
      key: "platinum",
      name: "Platinum",
      state: "in_progress",
      params: { windowDays: "90" },
      lockedReason: "needs_income",
      progress: {
        kind: "target",
        current: "0.00",
        target: "3000.00",
        percent: 0,
      },
    };
    const v = view({
      rank: "gold",
      ladder: [{ key: "gold", name: "Gold", state: "reached" }, platinum],
    });
    expect(text.ranks.headlineFor(v)).toBe("Gold · next: Platinum");
    expect(text.ranks.requirement(platinum, "USD")).toMatch(/Needs income/);
  });
});
