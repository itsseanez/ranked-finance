import { describe, expect, it } from "vitest";
import { atRiskFix, rankText } from "@/lib/rank-text";
import type { RankView } from "@/lib/ranks";

const diamond: RankView = { key: "diamond", name: "Diamond", state: "reached" };
const silver: RankView = {
  key: "silver",
  name: "Silver",
  state: "reached",
  params: { maxApr: "8.000" },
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

  it("explainsAStaleRankInsteadOfLeavingItBlank", () => {
    const stale: RankView = { ...gold, lockedReason: "reconnect_account" };
    expect(rankText.requirement(stale, "USD")).toBe(
      "Reconnect your bank so this can be checked",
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

describe("diamond to legend wording", () => {
  const rank = (key: string, name: string, params: RankView["params"]) =>
    ({ key, name, params }) as RankView;

  it("diamondAsksForAYear", () => {
    const r = rank("diamond", "Diamond", {
      spendingMultiple: "1",
      target: "24000.00",
    });
    expect(rankText.goal(r, "USD")).toBe(
      "invest a year of your spending ($24,000)",
    );
  });

  it("masterAsksForFiveYears", () => {
    const r = rank("master", "Master", {
      spendingMultiple: "5",
      target: "120000.00",
    });
    expect(rankText.goal(r, "USD")).toBe(
      "invest 5 years of your spending ($120,000)",
    );
  });

  it("legendAsksForTwentyFiveYears", () => {
    const r = rank("legend", "Legend", { spendingMultiple: "25" });
    expect(rankText.goal(r, "USD")).toBe("invest 25 years of your spending");
  });

  it("anUnknownRankGoalFallsBackToItsName", () => {
    expect(rankText.goal(rank("mythic", "Mythic", {}), "USD")).toBe("Mythic");
  });

  it("diamondAtRiskIsInvested", () => {
    const risk = {
      rank: "master",
      daysLeft: 5,
      causeRank: "diamond",
      shortfall: { kind: "target", current: "23600.00", target: "24000.00" },
    };
    const lad = [rank("diamond", "Diamond", {}), rank("master", "Master", {})];
    const line = rankText.fix(risk, lad, "USD");
    expect(line).toBe("$400 more invested keeps Master");
    expect(line).not.toMatch(/net worth/);
  });
});

describe("atRiskFix", () => {
  const goldRisk = {
    rank: "gold",
    daysLeft: 9,
    causeRank: "gold",
    reason: "reconnect_account",
  };
  const acct = (id: string, name: string, institutionName?: string) => ({
    id,
    name,
    institutionName,
    connectionId: `c-${institutionName ?? id}`,
  });

  it("reconnectNamesEachInstitutionOnce", () => {
    const fix = atRiskFix(
      {
        ...goldRisk,
        accounts: [
          acct("a1", "Checking", "Chase"),
          acct("a2", "Savings", "Chase"),
          acct("a3", "Card", "Amex"),
        ],
      },
      ladder,
    );
    expect(fix.text).toBe(
      "Reconnect Chase and Amex within 9 days to keep Gold.",
    );
    expect(fix.links).toEqual([
      {
        href: "/accounts#connection-c-Chase",
        label: "Reconnect Chase",
        ariaLabel: "Reconnect Chase (Checking)",
      },
      {
        href: "/accounts#connection-c-Chase",
        label: "Reconnect Chase",
        ariaLabel: "Reconnect Chase (Savings)",
      },
      { href: "/accounts#connection-c-Amex", label: "Reconnect Amex" },
    ]);
  });

  it("reconnectFallsBackToAccountName", () => {
    const fix = atRiskFix(
      { ...goldRisk, accounts: [acct("a1", "Joint checking")] },
      ladder,
    );
    expect(fix.text).toBe(
      "Reconnect Joint checking within 9 days to keep Gold.",
    );
    expect(fix.links).toEqual([
      {
        href: "/accounts#connection-c-a1",
        label: "Reconnect Joint checking",
      },
    ]);
  });

  it("saysWhetherTheDaysAreInTheSentence", () => {
    expect(
      atRiskFix({ ...goldRisk, reason: "enter_apr" }, ladder).hasDays,
    ).toBe(true);
    // A reason that goes through `fix` has no days in its sentence.
    const other = atRiskFix(
      { ...goldRisk, reason: "choose_emergency_fund" },
      ladder,
    );
    expect(other.text).toBe("Choose your emergency fund account to keep Gold");
    expect(other.hasDays).toBe(false);
    expect(atRiskFix({ rank: "diamond", daysLeft: 3 }, ladder).hasDays).toBe(
      false,
    );
  });

  it("aprFix", () => {
    const fix = atRiskFix({ ...goldRisk, reason: "enter_apr" }, ladder);
    expect(fix.text).toBe(
      "Enter the APR on your debt within 9 days to keep Gold.",
    );
    expect(fix.links).toEqual([]);
  });

  it("historyFix", () => {
    for (const reason of [
      "needs_spending_history",
      "needs_investing_history",
    ]) {
      expect(atRiskFix({ ...goldRisk, reason }, ladder).text).toBe(
        "Gold needs more history to check. You have 9 days before it drops.",
      );
    }
  });

  it("oneDayIsSingular", () => {
    const fix = atRiskFix(
      { ...goldRisk, daysLeft: 1, accounts: [acct("a1", "Checking", "Chase")] },
      ladder,
    );
    expect(fix.text).toBe("Reconnect Chase within 1 day to keep Gold.");
  });

  it("amountCaseKeepsTheMoneySentence", () => {
    const fix = atRiskFix(
      {
        rank: "diamond",
        daysLeft: 11,
        shortfall: { kind: "target", current: "99600.00", target: "100000.00" },
      },
      ladder,
    );
    expect(fix.text).toBe("$400 more keeps Diamond");
    expect(fix.links).toEqual([]);
  });

  it("explainsTheNewInvestingHistoryReason", () => {
    const platinum: RankView = {
      key: "platinum",
      name: "Platinum",
      lockedReason: "needs_investing_history",
    };
    expect(rankText.requirement(platinum, "USD")).toBe(
      "Needs a full month of transactions to measure investing",
    );
  });
});
