import { describe, expect, it } from "vitest";
import {
  atRiskFix,
  riskNeeds,
  projectionPhrase,
  projectionText,
  rankText,
} from "@/lib/rank-text";
import { rankOrder, type RankView } from "@/lib/ranks";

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
  {
    ...gold,
    state: "reached",
    progress: { ...gold.progress, current: "10000.00", percent: 100 },
  },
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
    expect(rankText.goal(r, "USD")).toBe("save a year of expenses ($24,000)");
  });

  it("masterAsksForFiveYears", () => {
    const r = rank("master", "Master", {
      spendingMultiple: "5",
      target: "120000.00",
    });
    expect(rankText.goal(r, "USD")).toBe("save 5 years of expenses ($120,000)");
  });

  it("legendAsksForTwentyFiveYears", () => {
    const r = rank("legend", "Legend", { spendingMultiple: "25" });
    expect(rankText.goal(r, "USD")).toBe("save 25 years of expenses");
  });

  it("anUnknownRankGoalFallsBackToItsName", () => {
    expect(rankText.goal(rank("mythic", "Mythic", {}), "USD")).toBe("Mythic");
  });

  it("diamondAtRiskIsSaved", () => {
    const risk = {
      rank: "master",
      daysLeft: 5,
      causeRank: "diamond",
      shortfall: { kind: "target", current: "23600.00", target: "24000.00" },
    };
    const lad = [rank("diamond", "Diamond", {}), rank("master", "Master", {})];
    const line = rankText.fix(risk, lad, "USD");
    expect(line).toBe("$400 more saved keeps Master");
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
        href: "/settings/institutions#connection-c-Chase",
        label: "Reconnect Chase",
        ariaLabel: "Reconnect Chase (Checking)",
      },
      {
        href: "/settings/institutions#connection-c-Chase",
        label: "Reconnect Chase",
        ariaLabel: "Reconnect Chase (Savings)",
      },
      {
        href: "/settings/institutions#connection-c-Amex",
        label: "Reconnect Amex",
      },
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
        href: "/settings/institutions#connection-c-a1",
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
    for (const reason of ["needs_spending_history"]) {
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

  it("platinumAsksOnlyForDebt", () => {
    const platinum = {
      key: "platinum",
      name: "Platinum",
      params: { coverBelowApr: "5.000" },
    } as RankView;
    expect(rankText.goal(platinum, "USD")).toBe(
      "pay off debt besides your mortgage",
    );
  });

  it("platinumShowsTheDebtLeft", () => {
    const platinum: RankView = {
      key: "platinum",
      name: "Platinum",
      progress: { kind: "remaining", count: 1, amount: "2000.00" },
    };
    expect(rankText.requirement(platinum, "USD")).toBe(
      "1 debt not yet covered · $2,000 left",
    );
  });
});

describe("projection wording", () => {
  const today = new Date("2026-12-11T15:00:00Z");
  const zone = "America/New_York";
  const projected = (key: string, projectedOn: string): RankView => ({
    key,
    name: key,
    state: "next",
    projection: "projected",
    projectedOn,
  });

  it("nearDatesShowTheDay", () => {
    const rank = projected("gold", "2027-01-20");
    expect(projectionPhrase(rank, today, zone)).toBe("around Jan 20");
    expect(projectionText(rank, today, zone)).toBe(
      "Around Jan 20 on current pace",
    );
  });

  it("farDatesShowTheMonth", () => {
    const rank = projected("gold", "2027-06-29");
    expect(projectionPhrase(rank, today, zone)).toBe("around June, 2027");
  });

  it("ninetyDaysIsStillTheDay", () => {
    expect(projectionPhrase(projected("gold", "2027-03-11"), today, zone)).toBe(
      "around Mar 11",
    );
    expect(projectionPhrase(projected("gold", "2027-03-12"), today, zone)).toBe(
      "around March, 2027",
    );
  });

  it("usesTheUsersZoneForToday", () => {
    // 02:00 UTC on Dec 11 is still Dec 10 in New York, so Mar 10 is 90 days out there.
    const early = new Date("2026-12-11T02:00:00Z");
    expect(projectionPhrase(projected("gold", "2027-03-10"), early, zone)).toBe(
      "around Mar 10",
    );
    expect(projectionPhrase(projected("gold", "2027-03-12"), early, zone)).toBe(
      "around March, 2027",
    );
  });

  it("noPaceSaysSo", () => {
    const rank: RankView = {
      key: "gold",
      state: "next",
      projection: "no_pace",
    };
    expect(projectionText(rank, today, zone)).toBe("Not at your current pace");
    expect(projectionPhrase(rank, today, zone)).toBeNull();
  });

  it("aRankThatComesWithALowerOneSaysSo", () => {
    const diamond: RankView = {
      key: "diamond",
      name: "Diamond",
      projection: "projected",
      projectedOn: "2027-06-11",
      unlocksWith: "platinum",
    };
    const ladder: RankView[] = [{ key: "platinum", name: "Platinum" }, diamond];
    expect(projectionText(diamond, today, zone, ladder)).toBe(
      "Unlocks with Platinum",
    );
  });

  it("unknownShowsNothing", () => {
    const unknown: RankView = { key: "gold", projection: "unknown" };
    const reached: RankView = { key: "gold", projection: "reached" };
    expect(projectionText(unknown, today, zone)).toBeNull();
    expect(projectionText(reached, today, zone)).toBeNull();
  });

  it("diamondNamesTheAssumption", () => {
    // The rate is the server's `growth` field, not a number written here.
    const rank = projected("diamond", "2027-06-29");
    expect(projectionText(rank, today, zone, [rank], "0.07")).toBe(
      "Around June, 2027 on current pace · assumes 7% a year investment return, after inflation",
    );
    expect(projectionText(rank, today, zone, [rank], "0.06")).toBe(
      "Around June, 2027 on current pace · assumes 6% a year investment return, after inflation",
    );
    expect(
      projectionText(projected("gold", "2027-06-29"), today, zone, [], "0.07"),
    ).not.toContain("assumes");
  });
});

describe("what holding a rank means", () => {
  it("saysWhatEachRankActuallyAsks", async () => {
    const { achieved } = await import("@/lib/rank-text");
    const rank = (key: string, params: Record<string, string>): RankView => ({
      key,
      params,
    });
    expect(achieved(rank("bronze", { emergencyFund: "1000.00" }), "USD")).toBe(
      "saved a $1,000 emergency fund",
    );
    expect(achieved(rank("silver", { maxApr: "8.000" }), "USD")).toBe(
      "no debt over 8% APR besides a mortgage",
    );
    expect(achieved(rank("gold", { spendingMonths: "3" }), "USD")).toBe(
      "saved 3 months of their expenses",
    );
    expect(achieved(rank("platinum", { coverBelowApr: "5.000" }), "USD")).toBe(
      "no debt except a mortgage, or loans under 5% APR they could pay off today",
    );
    expect(achieved(rank("diamond", { spendingMultiple: "1" }), "USD")).toBe(
      "saved a year of their expenses",
    );
    expect(achieved(rank("legend", { spendingMultiple: "25" }), "USD")).toBe(
      "saved 25 years of their expenses",
    );
  });
});

describe("what a rank frees you to do", () => {
  it("everyRankHasALineThatNeverRepeatsWhatItAsksFor", () => {
    const line = (key: string) =>
      rankText.freedom({
        key,
        params: { spendingMultiple: "25", spendingMonths: "3" },
      });
    for (const key of rankOrder) {
      expect(line(key)).not.toBe("");
      expect(line(key)).not.toMatch(/\d|\byears?\b|\bmonths?\b/);
    }
    expect(line("platinum")).toBe(
      "Your paycheck is yours again, not the bank's.",
    );
  });
});

describe("what you've saved, in your own expenses", () => {
  it("doesTheMathForWhereYouAre", async () => {
    const { savedLine } = await import("@/lib/rank-text");
    const target = (
      key: string,
      params: Record<string, string>,
      current: string,
      goal: string,
    ) =>
      ({
        key,
        params,
        progress: { kind: "target", current, target: goal },
      }) as RankView;
    // $3,656,798 against a 25-year target of $1,200,000 is 76 years of expenses.
    expect(
      savedLine(
        target(
          "legend",
          { spendingMultiple: "25" },
          "3656798.04",
          "1200000.00",
        ),
        "USD",
      ),
    ).toBe("You've saved $3,656,798, 76 years of your expenses.");
    expect(
      savedLine(
        target("diamond", { spendingMultiple: "1" }, "60000.00", "48000.00"),
        "USD",
      ),
    ).toBe("You've saved $60,000, a year of your expenses.");
    expect(
      savedLine(
        target("gold", { spendingMonths: "3" }, "13000.00", "10000.00"),
        "USD",
      ),
    ).toBe("You've saved $13,000, 3 months of your expenses.");
    expect(
      savedLine(
        target("gold", { spendingMonths: "3" }, "20000.00", "10000.00"),
        "USD",
      ),
    ).toBe("You've saved $20,000, 6 months of your expenses.");
  });
});

describe("savedAmount", () => {
  it("namesTheUnitExplicitly", async () => {
    const { savedAmount } = await import("@/lib/rank-text");
    const target = (
      key: string,
      params: Record<string, string>,
      current: string,
      goal: string,
    ) =>
      ({
        key,
        params,
        progress: { kind: "target", current, target: goal },
      }) as RankView;
    expect(
      savedAmount(
        target("legend", { spendingMultiple: "25" }, "3656798.04", "1200000"),
      ),
    ).toEqual({ value: 76, unit: "years" });
    expect(
      savedAmount(target("gold", { spendingMonths: "3" }, "20000", "10000")),
    ).toEqual({ value: 6, unit: "months" });
    // A Diamond in a grace period under a year: months, never read as years.
    expect(
      savedAmount(
        target("diamond", { spendingMultiple: "1" }, "45000", "48000"),
      ),
    ).toEqual({ value: 11, unit: "months" });
    expect(savedAmount({ key: "silver" } as RankView)).toBeNull();
  });

  // The division leaves float dust: exactly 28 years came out as 27.999999999999996.
  it("anExactWholeNumberNeverFloorsToTheOneBelow", async () => {
    const { savedAmount } = await import("@/lib/rank-text");
    const saved = (
      key: string,
      params: Record<string, string>,
      current: number,
      goal: number,
    ) =>
      savedAmount({
        key,
        params,
        progress: {
          kind: "target",
          current: current.toFixed(2),
          target: goal.toFixed(2),
        },
      } as RankView);
    const year = 41234.56;
    for (let n = 25; n <= 100; n++) {
      expect(
        saved("legend", { spendingMultiple: "25" }, n * year, 25 * year),
      ).toEqual({ value: n, unit: "years" });
    }
    const month = 1234.57;
    for (let n = 1; n <= 36; n++) {
      expect(
        saved("gold", { spendingMonths: "3" }, n * month, 3 * month),
      ).toEqual({ value: n, unit: "months" });
    }
    // A grace period under a year, in months of a 3-year target.
    for (let n = 1; n <= 11; n++) {
      expect(
        saved("master", { spendingMultiple: "3" }, n * month, 36 * month),
      ).toEqual({ value: n, unit: "months" });
    }
  });
});

describe("atRiskFix with more than one rank short", () => {
  const target = (current: string, bar: string) => ({
    kind: "target",
    current,
    target: bar,
  });
  const gold = {
    key: "gold",
    name: "Gold",
    progress: target("1000.00", "26703.24"),
  };
  const risk = {
    rank: "legend",
    causeRank: "gold",
    daysLeft: 13,
    shortfall: gold.progress,
  };
  const legend = (current: string) => ({
    key: "legend",
    name: "Legend",
    params: { spendingMultiple: "25" },
    progress: target(current, "2500000.00"),
  });

  it("saysFixingOneKeepsTheRankOnlyWhenNothingElseIsShort", () => {
    expect(atRiskFix(risk, [gold, legend("2500000.00")])).toMatchObject({
      text: "$25,703.24 more in your emergency fund keeps Legend",
      hasDays: false,
    });
  });

  it("namesEverythingElseTheRankNeeds", () => {
    const grandmaster = {
      key: "grandmaster",
      name: "Grandmaster",
      progress: target("600000.00", "1000000.00"),
    };
    // Grandmaster's shortfall is part of Legend's, so only Legend's shows.
    expect(
      atRiskFix(risk, [gold, grandmaster, legend("600000.00")]),
    ).toMatchObject({
      text: "$25,703.24 more in your emergency fund within 13 days. Legend also needs $1,900,000 more saved.",
      hasDays: true,
    });
    const platinum = {
      key: "platinum",
      name: "Platinum",
      progress: { kind: "remaining", count: 2, amount: "5000.00" },
    };
    expect(atRiskFix(risk, [gold, platinum, legend("600000.00")]).text).toBe(
      "$25,703.24 more in your emergency fund within 13 days. Legend also needs $5,000 of debt paid off or covered and $1,900,000 more saved.",
    );
  });

  // The server sends the highest short rank's amount on the cause's measure, whatever the cause.
  it("neverRepeatsTheAmountCountingDown", () => {
    const bronze = {
      key: "bronze",
      name: "Bronze",
      progress: target("10.00", "1000.00"),
    };
    const fund = { ...gold, progress: target("10.00", "26703.24") };
    const slipped = {
      ...risk,
      causeRank: "bronze",
      shortfall: fund.progress,
    };
    expect(atRiskFix(slipped, [bronze, fund, legend("600000.00")]).text).toBe(
      "$26,693.24 more in your emergency fund within 13 days. Legend also needs $1,900,000 more saved.",
    );
    expect(atRiskFix(slipped, [bronze, fund, legend("2500000.00")]).text).toBe(
      "$26,693.24 more in your emergency fund keeps Legend",
    );
  });

  it("listsEachNeedOnceWithTheOneCountingDownFirst", () => {
    const platinum = {
      key: "platinum",
      name: "Platinum",
      progress: { kind: "remaining", count: 2, amount: "5000.00" },
    };
    const investedFirst = {
      rank: "legend",
      causeRank: "grandmaster",
      daysLeft: 3,
      shortfall: legend("600000.00").progress,
    };
    const all = [gold, platinum, legend("600000.00")];
    expect(riskNeeds(risk, all, "USD")).toMatchObject([
      { measure: "fund", amount: "$25,703.24 to go" },
      {
        measure: "debts",
        amount: "$5,000 to go",
        detail: "2 debts to pay off or cover",
      },
      {
        measure: "savings",
        amount: "$1,900,000 to go",
        label: "Total savings",
        detail: "$600,000 of $2,500,000",
        basis: "25 years of expenses",
      },
    ]);
    expect(
      riskNeeds(investedFirst, all, "USD").map((need) => need.measure),
    ).toEqual(["savings", "fund", "debts"]);
    // Something to do, not an amount: the sentence and its links say it.
    expect(riskNeeds({ ...risk, reason: "enter_apr" }, all, "USD")).toEqual([]);
  });

  // A rank you don't hold isn't part of keeping the one you do.
  it("leavesOutRanksAboveTheHeldOne", () => {
    expect(
      atRiskFix({ ...risk, rank: "gold" }, [gold, legend("600000.00")]).text,
    ).toBe("$25,703.24 more keeps Gold");
  });
});
