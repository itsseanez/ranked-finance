import { describe, expect, it } from "vitest";
import { rankText } from "@/lib/rank-text";
import type { RankView } from "@/lib/ranks";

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
    expect(rankText.fix(risk, diamond, "USD")).toBe("$400 more keeps Diamond");
    expect(rankText.daysToRecover(11)).toBe("11 days to recover");
    expect(rankText.daysToRecover(1)).toBe("1 day to recover");
  });

  it("leadsWithThePayoffFixForRemaining", () => {
    const risk = {
      rank: "diamond",
      daysLeft: 3,
      shortfall: { kind: "remaining", count: 1, amount: "1200.00" },
    };
    expect(rankText.fix(risk, diamond, "USD")).toBe(
      "Paying off $1,200 keeps Diamond",
    );
  });

  it("neverBlamesTheUser", () => {
    const risk = { rank: "diamond", daysLeft: 2 };
    const all = [
      rankText.fix(risk, diamond, "USD"),
      rankText.atRiskHeadline("Diamond", 2),
      rankText.daysToRecover(2),
      rankText.requirement(gold, "USD"),
      rankText.goal(gold, "USD"),
      ...Object.values(rankText.states),
    ].join(" ");
    expect(all).not.toMatch(/lost|failed|unrealistic/i);
  });
});
