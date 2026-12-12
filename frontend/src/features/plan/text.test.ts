import { describe, expect, it } from "vitest";
import { text } from "@/features/plan/text";
import type { PlanStep } from "@/lib/plan";
import type { RankView } from "@/lib/ranks";

const ladder: RankView[] = [
  { key: "silver", name: "Silver", params: { maxApr: "8.000" } },
  { key: "gold", name: "Gold" },
  { key: "platinum", name: "Platinum", params: { investedShare: "0.15" } },
  { key: "diamond", name: "Diamond" },
];
const context = { currency: "USD", ladder };

const step = (over: Partial<PlanStep>): PlanStep => ({
  kind: "rank",
  number: 1,
  status: "now",
  projection: "unknown",
  reachable: true,
  ...over,
});

describe("step text", () => {
  it("aReachedSilverSaysNoDebtOverItsApr", () => {
    const silver = step({
      rank: "silver",
      action: "no_high_interest_debt",
      number: 0,
      status: "done",
    });
    expect(text.step.title(silver, context)).toBe(
      "No cards or loans over 8% APR",
    );
  });

  it("debtStepTitleNamesTheAccount", () => {
    const card = step({
      rank: "silver",
      action: "pay_off_debt",
      accountName: "Capital One card",
      current: "1520.00",
      target: "0.00",
      apr: "29.990",
    });
    expect(text.step.title(card, context)).toBe("Pay off the Capital One card");
    expect(text.step.detail(card, context)).toBe("$1,520 left · 29.99% APR");
  });

  it("emergencyFundStepNamesTheTarget", () => {
    const fund = step({
      rank: "gold",
      action: "save_emergency_fund",
      status: "later",
      number: 3,
      current: "1000.00",
      target: "6900.00",
      percent: 14,
    });
    expect(text.step.title(fund, context)).toBe("Emergency fund to $6,900");
    // With no one account to name (none or several marked), it speaks of the fund.
    expect(text.step.detail(fund, context)).toBe(
      "$1,000 saved in your emergency fund",
    );
    // The one marked account is named.
    expect(
      text.step.detail({ ...fund, accountName: "Ally Savings" }, context),
    ).toBe("$1,000 saved in Ally Savings");
    expect(text.step.title({ ...fund, target: undefined }, context)).toBe(
      "Grow your emergency fund",
    );
  });

  it("investingShowsLastMonthsShare", () => {
    const invest = step({
      rank: "platinum",
      action: "invest_share",
      status: "later",
      number: 5,
      investedShareLastMonth: "0.0612",
    });
    expect(text.step.title(invest, context)).toBe("Invest 15% of your income");
    expect(text.step.detail(invest, context)).toBe("You're at 6%");
    expect(
      text.step.detail(
        {
          ...invest,
          investedShareLastMonth: undefined,
          lockedReason: "needs_income",
        },
        context,
      ),
    ).toBe("Needs income last month to measure investing");
  });

  it("recoveryTagLeadsWithDaysLeft", () => {
    // The step fixes Bronze, but the tag names the rank it keeps.
    const keeps = step({
      rank: "bronze",
      recovery: "keeps",
      daysLeft: 9,
      recoveryRank: "gold",
    });
    expect(text.step.recoveryTag(keeps, ladder)).toBe(
      "Keeps Gold · 9 days left",
    );
    expect(text.step.recoveryTag({ ...keeps, daysLeft: 1 }, ladder)).toBe(
      "Keeps Gold · 1 day left",
    );
    expect(
      text.step.recoveryTag(
        step({ rank: "bronze", recovery: "earns_back", recoveryRank: "gold" }),
        ladder,
      ),
    ).toBe("Earns back Gold");
    expect(text.step.recoveryTag(step({}), ladder)).toBeNull();
  });

  it("laterStepsSayWhatTheyGetAfterThePreviousStep", () => {
    const loan = step({
      rank: "platinum",
      action: "pay_off_debt",
      accountName: "auto loan",
      number: 2,
      status: "next",
      current: "8450.00",
      target: "0.00",
      apr: "6.900",
      monthlyAmount: "1900.00",
    });
    expect(text.step.detail(loan, context)).toBe(
      "$8,450 left · 6.9% APR · about $1,900 a month after step 1",
    );
    // The first step gets the money now, so there is no "after".
    expect(text.step.detail({ ...loan, number: 1 }, context)).toBe(
      "$8,450 left · 6.9% APR",
    );
  });

  it("noPaceSaysSo", () => {
    const today = new Date("2026-12-11T12:00:00Z");
    expect(text.step.date(step({ projection: "no_pace" }), today, "UTC")).toBe(
      "Not at your current pace",
    );
    expect(
      text.step.date(
        step({ projection: "projected", projectedOn: "2027-01-08" }),
        today,
        "UTC",
      ),
    ).toBe("Around Jan 8");
    expect(text.step.date(step({ projection: "unknown" }), today, "UTC")).toBe(
      null,
    );
  });
});
