import { describe, expect, it } from "vitest";
import { rankText } from "@/lib/rank-text";
import type { RankView } from "@/lib/ranks";

const diamond: RankView = { key: "diamond", name: "Diamond", state: "reached" };
const silver: RankView = {
  key: "silver",
  name: "Silver",
  state: "reached",
  params: { maxApr: "8.000", highInterestDropDays: "0" },
};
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

const ladder: RankView[] = [
  { key: "bronze", name: "Bronze", state: "reached" },
  silver,
  { ...gold, state: "reached" },
  diamond,
];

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
    expect(rankText.fix(risk, ladder, "USD")).toBe("$400 more keeps Diamond");
    expect(rankText.daysToRecover(11)).toBe("11 days to recover");
    expect(rankText.daysToRecover(1)).toBe("1 day to recover");
  });

  it("leadsWithThePayoffFixForRemaining", () => {
    const risk = {
      rank: "diamond",
      daysLeft: 3,
      shortfall: { kind: "remaining", count: 1, amount: "1200.00" },
    };
    expect(rankText.fix(risk, ladder, "USD")).toBe(
      "Paying off $1,200 keeps Diamond",
    );
  });

  // Ranks stack: Diamond is usually at risk because a lower rank slipped, and the fix is there.
  it("namesTheLowerRankThatSlipped", () => {
    const risk = {
      rank: "diamond",
      daysLeft: 12,
      causeRank: "gold",
      shortfall: {
        kind: "target",
        current: "8600.00",
        target: "9000.00",
        percent: 95,
      },
    };
    expect(rankText.fix(risk, ladder, "USD")).toBe(
      "$400 more in your emergency fund keeps Diamond",
    );
  });

  // Bronze slipped, but keeping Gold takes the fund all the way to Gold's line.
  it("statesTheAmountThatKeepsTheRankAtRisk", () => {
    const risk = {
      rank: "gold",
      daysLeft: 11,
      causeRank: "bronze",
      shortfall: {
        kind: "target",
        current: "800.00",
        target: "9000.00",
        percent: 8,
      },
    };
    expect(rankText.fix(risk, ladder, "USD")).toBe(
      "$8,200 more in your emergency fund keeps Gold",
    );
  });

  it("namesTheDebtToPayOffForALowerRank", () => {
    const risk = {
      rank: "diamond",
      daysLeft: 12,
      causeRank: "silver",
      shortfall: { kind: "remaining", count: 1, amount: "1200.00" },
    };
    expect(rankText.fix(risk, ladder, "USD")).toBe(
      "Paying off $1,200 keeps Diamond",
    );
  });

  it("saysWhatToDoWhenTheFixIsNotAnAmount", () => {
    const risk = {
      rank: "gold",
      daysLeft: 9,
      causeRank: "silver",
      reason: "enter_apr",
      shortfall: { kind: "remaining", count: 1, amount: "9000.00" },
    };
    expect(rankText.fix(risk, ladder, "USD")).toBe(
      "Enter the APR on your debt to keep Gold",
    );
  });

  it("asksForTheAprOnAnyKindOfDebt", () => {
    const locked: RankView = { ...silver, lockedReason: "enter_apr" };
    expect(rankText.requirement(locked, "USD")).toBe(
      "Enter the APR on your debt",
    );
  });

  it("neverBlamesTheUser", () => {
    const risk = { rank: "diamond", daysLeft: 2 };
    const all = [
      rankText.fix(risk, ladder, "USD"),
      rankText.atRiskHeadline("Diamond", 2),
      rankText.daysToRecover(2),
      rankText.requirement(gold, "USD"),
      rankText.goal(gold, "USD"),
      ...Object.values(rankText.states),
    ].join(" ");
    expect(all).not.toMatch(/lost|failed|unrealistic/i);
  });
});

describe("earning wording", () => {
  const bronze: RankView = {
    key: "bronze",
    name: "Bronze",
    state: "in_progress",
    earnDays: 14,
    earningDays: 6,
    progress: {
      kind: "target",
      current: "1200.00",
      target: "1000.00",
      percent: 100,
    },
  };

  it("countsTheDaysOfARankBeingEarned", () => {
    expect(rankText.earning(bronze)).toBe("Day 6 of 14");
    expect(rankText.earningTail(bronze)).toBe("earning Bronze · day 6 of 14");
  });

  it("hasNoCountForARankThatIsNotBeingEarned", () => {
    expect(rankText.earning(gold)).toBeNull();
    expect(rankText.earningTail(gold)).toBeNull();
  });
});
