import { describe, expect, it } from "vitest";
import {
  dateChange,
  editableAmount,
  estimatedShift,
  fromCents,
  incomeText,
  payMix,
  RANGE_END,
  RANGE_START,
  rangePosition,
  steadyMonthly,
  toCents,
} from "@/features/plan/income-text";
import { optionsText, spendLessText } from "@/features/plan/options-text";
import { text } from "@/features/plan/text";
import { findPlanStep, type PlanStep } from "@/lib/plan";
import type { RankView } from "@/lib/ranks";

const ladder: RankView[] = [
  { key: "silver", name: "Silver", params: { maxApr: "8.000" } },
  { key: "gold", name: "Gold" },
  { key: "platinum", name: "Platinum", params: { coverBelowApr: "5.000" } },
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

  it("recoveryTagOnlySaysKeepsWhenTheStepIsEnough", () => {
    const short = { kind: "target", current: "600.00", target: "1000.00" };
    const fund = step({
      rank: "gold",
      recovery: "keeps",
      daysLeft: 13,
      recoveryRank: "diamond",
    });
    const withShort = (...keys: string[]) =>
      ladder.map((r) =>
        keys.includes(r.key ?? "") ? { ...r, progress: short } : r,
      );
    expect(text.step.recoveryTag(fund, withShort("gold"))).toBe(
      "Keeps Diamond · 13 days left",
    );
    expect(text.step.recoveryTag(fund, withShort("gold", "diamond"))).toBe(
      "Needed for Diamond · 13 days left",
    );
    expect(
      text.step.recoveryTag(
        { ...fund, recovery: "earns_back" },
        withShort("gold", "diamond"),
      ),
    ).toBe("Needed to earn back Diamond");
    // One of several debts isn't enough either.
    expect(
      text.step.recoveryTag({ ...fund, partIndex: 1, partCount: 2 }, ladder),
    ).toBe("Needed for Diamond · 13 days left");
    // A rank above the one at risk doesn't matter to keeping it.
    expect(
      text.step.recoveryTag(
        { ...fund, recoveryRank: "platinum" },
        withShort("gold", "diamond"),
      ),
    ).toBe("Keeps Platinum · 13 days left");
  });

  it("aLaterStepShowsOnlyItsOwnNumbers", () => {
    const loan = step({
      rank: "platinum",
      action: "pay_off_debt",
      accountName: "auto loan",
      number: 2,
      status: "next",
      current: "8450.00",
      target: "0.00",
      apr: "6.900",
    });
    expect(text.step.detail(loan, context)).toBe("$8,450 left · 6.9% APR");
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

describe("spending above income", () => {
  it("theStepIsNamedAndTheOthersWait", () => {
    const guard = step({
      kind: "cash_flow",
      action: "spend_less_than_income",
      current: "5440.00",
      target: "4800.00",
    });
    expect(text.step.title(guard, context)).toBe(
      "Spend less than you bring in",
    );
    expect(text.step.detail(guard, context)).toBe("");
    const waiting = step({ status: "waiting", projection: "waiting" });
    expect(text.step.statusWord(waiting)).toBe("Waiting");
    expect(text.step.date(waiting, new Date(), "UTC")).toBe(
      "Waiting until cash flow is positive",
    );
  });

  it("namesASharedYearOnce", () => {
    expect(spendLessText.body(["2026-10", "2026-11"])).toMatch(
      /^In Oct and Nov 2026, spending/,
    );
    expect(spendLessText.body(["2026-12", "2027-01"])).toMatch(
      /^In Dec 2026 and Jan 2027, spending/,
    );
  });
});

describe("options for a late goal", () => {
  it("aLaterDateInTheSameMonthNamesItsDay", () => {
    const later = (projectedOn: string, monthsLater: number) =>
      optionsText.laterDate(
        { projectedOn, targetAmount: "15000.00", monthsLater },
        "2027-10-01",
        "USD",
      );
    expect(later("2027-11-20", 1)).toEqual({
      title: "Reach $15,000 by Nov 2027",
      detail: "+1 month at current pace",
      apply: "Use Nov 2027",
    });
    // The server says at least 1 month, but "Oct 2027" would read as no change.
    expect(later("2027-10-20", 1)).toEqual({
      title: "Reach $15,000 by Oct 20, 2027",
      detail: "Later that month at current pace",
      apply: "Use Oct 20, 2027",
    });
  });

  it("shiftsAgreeWithTheirNumber", () => {
    const shifts = (extraShiftsPerWeek: number, estimated: boolean) =>
      optionsText.extraShifts(
        {
          extraShiftsPerWeek,
          sourceName: "Mercy Hospital",
          addedMonthly: "720.00",
          projectedOn: "2027-06-20",
          estimated,
        },
        "USD",
      );
    expect(shifts(1, true)).toEqual({
      title: "1 extra shift a week reaches it by Jun 2027",
      detail: "+$720/mo from Mercy Hospital (estimated)",
    });
    expect(shifts(2, false)).toEqual({
      title: "2 extra shifts a week reach it by Jun 2027",
      detail: "+$720/mo from Mercy Hospital",
    });
    expect(
      optionsText.extraShifts(
        {
          extraShiftsPerWeek: 1,
          sourceName: "Rideshare",
          sourceType: "gig",
          addedMonthly: "360.00",
          projectedOn: "2027-06-20",
          estimated: false,
        },
        "USD",
      ),
    ).toEqual({
      title: "1 extra session a week reaches it by Jun 2027",
      detail: "+$360/mo from Rideshare",
    });
    expect(
      optionsText.extraShifts(
        {
          extraShiftsPerWeek: 2,
          sourceName: "Rideshare",
          sourceType: "gig",
          addedMonthly: "720.00",
          projectedOn: "2027-06-20",
          estimated: false,
        },
        "USD",
      ),
    ).toEqual({
      title: "2 extra sessions a week reach it by Jun 2027",
      detail: "+$720/mo from Rideshare",
    });
  });
});

describe("steady pay", () => {
  it("countsOnlyThePaydaysEveryMonthHas", () => {
    expect(steadyMonthly("4600.00", "biweekly")).toBe("9200.00");
    expect(steadyMonthly("4600.00", "semimonthly")).toBe("9200.00");
    expect(steadyMonthly("600.00", "weekly")).toBe("2400.00");
    expect(steadyMonthly("5000.00", "monthly")).toBe("5000.00");
    expect(steadyMonthly("300.00", "irregular")).toBe("300.00");
  });

  it("neverRoundsACent", () => {
    // 1.15 * 100 is 114.99999999999999 as a float.
    expect(toCents("1.15")).toBe(115);
    expect(steadyMonthly("1132.55", "weekly")).toBe("4530.20");
    expect(steadyMonthly("0.29", "biweekly")).toBe("0.58");
    expect(steadyMonthly("999999999999.99", "weekly")).toBe("3999999999999.96");
    expect(fromCents(-5)).toBe("-0.05");
    expect(toCents("-0.05")).toBe(-5);
  });

  it("estimatesAShiftAsTheServerDoes", () => {
    // SteadyPay.effectiveShiftPay: over the payday's most working days, half up to the dollar.
    expect(estimatedShift("1800.00", "biweekly")).toBe("180.00");
    expect(estimatedShift("602.50", "weekly")).toBe("121.00");
    expect(estimatedShift("602.49", "weekly")).toBe("120.00");
    expect(estimatedShift("1.00", "monthly")).toBe("1.00");
  });

  it("splitsActivePayIntoFixedAndVariable", () => {
    const source = (type: string, monthlyAmount: string, active = true) => ({
      type,
      monthlyAmount,
      active,
    });
    expect(
      payMix([
        source("salary", "750.10"),
        source("tips", "250.20"),
        source("gig", "0.10"),
        source("salary", "999.00", false),
      ]),
    ).toMatchObject({ fixed: "750.10", variable: "250.30", both: true });
    expect(payMix([source("salary", "750.00")]).both).toBe(false);
  });

  it("saysWhichMonthsBringExtra", () => {
    const note = incomeText.dialog.extraNote;
    expect(note("salary", "biweekly")).toBe(
      "Months with a 3rd paycheck count as extra pay toward Step 1.",
    );
    expect(note("tips", "weekly")).toBe(
      "Months with a 5th paycheck and high-tip periods count as extra pay toward Step 1.",
    );
    expect(note("salary", "monthly")).toBe(
      "Anything above this counts as extra pay toward Step 1.",
    );
  });

  it("editableAmountsKeepTheirCents", () => {
    expect(editableAmount("4600.00")).toBe("4,600");
    expect(editableAmount("1234567.50")).toBe("1,234,567.50");
    expect(editableAmount(undefined)).toBe("");
  });
});

describe("range track", () => {
  it("keepsEveryMarkInsideTheRange", () => {
    const at = (amount: string) => rangePosition(amount, "500.00", "900.00");
    expect(at("500.00")).toBe(RANGE_START);
    expect(at("700.00")).toBe(50);
    expect(at("900.00")).toBe(RANGE_END);
    expect(at("100.00")).toBe(RANGE_START);
    expect(at("5000.00")).toBe(RANGE_END);
    expect(rangePosition("500.00", "500.00", "500.00")).toBe(50);
  });
});

describe("shift savings", () => {
  const on = (projectedOn: string, daysSooner = 0, monthsSooner = 0) => ({
    projection: "projected",
    projectedOn,
    daysSooner,
    monthsSooner,
  });

  it("underAMonthReadsInDaysEvenAcrossMonths", () => {
    expect(dateChange(on("2027-01-02"), on("2026-12-28", 5, 1))).toEqual({
      from: "Jan 2, 2027",
      to: "Dec 28, 2026",
      badge: "5 days sooner",
      sooner: true,
    });
    expect(dateChange(on("2027-01-02"), on("2027-01-01", 1, 0))?.badge).toBe(
      "1 day sooner",
    );
  });

  it("longerReadsInMonths", () => {
    expect(dateChange(on("2027-06-28"), on("2027-05-20", 39, 1))).toEqual({
      from: "Jun 2027",
      to: "May 2027",
      badge: "1 month sooner",
      sooner: true,
    });
    expect(dateChange(on("2027-05-15"), on("2027-04-15", 30, 1))).toEqual({
      from: "May 2027",
      to: "Apr 2027",
      badge: "1 month sooner",
      sooner: true,
    });
    expect(dateChange(on("2027-03-15"), on("2027-02-15", 28, 1))).toEqual({
      from: "Mar 2027",
      to: "Feb 2027",
      badge: "1 month sooner",
      sooner: true,
    });
  });

  it("noChangeAndNoDateAreSaidPlainly", () => {
    const none = { projection: "no_pace" };
    expect(dateChange(on("2027-06-28"), on("2027-06-28"))).toMatchObject({
      from: null,
      badge: "Same date",
      sooner: false,
    });
    expect(dateChange(none, none)).toMatchObject({
      to: "No date yet",
      badge: null,
    });
    expect(dateChange(none, on("2028-02-01"))?.badge).toBe("Unlocks a date");
    expect(
      dateChange({ projection: "unknown" }, { projection: "unknown" }),
    ).toBeNull();
  });
});

describe("findPlanStep", () => {
  it("looksThroughEverySection", () => {
    const goal = step({ id: "g1", kind: "goal" });
    const plan = {
      route: [
        { kind: "rank", steps: [step({ id: "gold:x" })] },
        { kind: "goals", steps: [goal] },
      ],
    };
    expect(findPlanStep(plan, "g1")).toBe(goal);
    expect(findPlanStep(plan, "gone")).toBeUndefined();
    expect(findPlanStep(plan, null)).toBeUndefined();
  });
});
