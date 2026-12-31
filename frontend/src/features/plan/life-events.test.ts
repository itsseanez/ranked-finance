import { describe, expect, it } from "vitest";
import {
  autoRetiresOn,
  blankFill,
  costChangeAmount,
  dualTarget,
  editableCostChange,
  eventPreview,
  isCostChangeOnly,
  isoDay,
  lifeEventOf,
  lifeEventPresets,
  presetFill,
  refill,
  signedCostChange,
  staysRetired,
} from "@/features/plan/life-events";
import type { PlanStep } from "@/lib/plan";

describe("presets", () => {
  it("matchTheServersKeysAndAmounts", () => {
    expect(lifeEventPresets.map((p) => [p.key, p.oneTime, p.monthly])).toEqual([
      ["custom", "0.00", "0.00"],
      ["move_out", "4500.00", "1650.00"],
      ["new_car", "5000.00", "550.00"],
      ["baby", "3500.00", "1200.00"],
      ["wedding", "15000.00", "0.00"],
      ["new_job", "1000.00", "0.00"],
    ]);
  });

  it("fillTheFormAsSomeoneWouldTypeIt", () => {
    expect(presetFill("move_out")).toEqual({
      name: "Move out",
      amount: "4,500",
      cost: "1,650",
      direction: "adds",
    });
    expect(presetFill("wedding").cost).toBe("");
    expect(presetFill("custom")).toEqual(blankFill);
  });
});

describe("refill", () => {
  const moveOut = presetFill("move_out");
  const baby = presetFill("baby");

  it("replacesWhatTheLastPresetFilledIn", () => {
    expect(refill(moveOut, moveOut, baby)).toEqual(baby);
    expect(refill(moveOut, moveOut, blankFill)).toEqual(blankFill);
  });

  it("keepsWhatSomeoneTyped", () => {
    expect(
      refill({ ...moveOut, name: "Denver", amount: "6,000" }, moveOut, baby),
    ).toEqual({ ...baby, name: "Denver", amount: "6,000" });
  });

  it("aFlippedDirectionKeepsItsAmount", () => {
    const flipped = { ...moveOut, direction: "reduces" as const };
    expect(refill(flipped, moveOut, baby)).toMatchObject({
      name: "Baby",
      cost: "1,650",
      direction: "reduces",
    });
  });
});

describe("signed cost change", () => {
  it.each([
    ["1650.00", "adds", "1650.00"],
    ["1200.00", "reduces", "-1200.00"],
    ["0.50", "reduces", "-0.50"],
    ["0.10", "adds", "0.10"],
    ["0.00", "reduces", "0.00"],
  ] as const)("%s %s is %s", (amount, direction, signed) => {
    expect(signedCostChange(amount, direction)).toBe(signed);
  });

  it("goesBackToTheFormsTwoFields", () => {
    expect(editableCostChange("-1200.50")).toEqual({
      cost: "1,200.50",
      direction: "reduces",
    });
    expect(editableCostChange("1650.00")).toEqual({
      cost: "1,650",
      direction: "adds",
    });
    expect(editableCostChange(undefined)).toEqual({
      cost: "",
      direction: "adds",
    });
  });

  it("readsWithItsSign", () => {
    expect(costChangeAmount("1650.00", "USD")).toBe("+$1,650/mo");
    expect(costChangeAmount("-0.50", "USD")).toBe("-$0.50/mo");
  });
});

describe("eventPreview", () => {
  const plan = {
    income: "4800.00",
    expenses: "3200.10",
    freePerMonth: "1599.90",
  };

  it("movesSpendingAndFreeMoneyByTheSameCents", () => {
    expect(eventPreview(plan, "1150.05")).toEqual({
      spendingBefore: "3200.10",
      spendingAfter: "4350.15",
      freeBefore: "1599.90",
      freeAfter: "449.85",
      tight: false,
    });
    expect(eventPreview(plan, "-1200.10")).toMatchObject({
      spendingAfter: "2000.00",
      freeAfter: "2800.00",
    });
  });

  it("isTightWhenNothingIsLeft", () => {
    expect(eventPreview(plan, "1599.89")?.tight).toBe(false);
    expect(eventPreview(plan, "1599.90")).toMatchObject({
      freeAfter: "0.00",
      tight: true,
    });
    expect(eventPreview(plan, "2000.00")).toMatchObject({
      freeAfter: "-400.10",
      tight: true,
    });
  });

  it("spendingNeverDropsBelowNothing", () => {
    expect(eventPreview(plan, "-9000.00")).toMatchObject({
      spendingAfter: "0.00",
      freeAfter: "4800.00",
    });
  });

  it("startsFromThePagesOwnFreeFigure", () => {
    const blocked = {
      income: "4800.00",
      expenses: "5200.00",
      freePerMonth: "0.00",
    };
    expect(eventPreview(blocked, "-1000.00")).toMatchObject({
      freeBefore: "0.00",
      freeAfter: "600.00",
      tight: false,
    });
  });

  it("saysNothingWithoutAChangeOrTheAverages", () => {
    expect(eventPreview(plan, null)).toBeNull();
    expect(eventPreview(plan, "0.00")).toBeNull();
    expect(eventPreview({ ...plan, expenses: undefined }, "50.00")).toBeNull();
    expect(eventPreview({ ...plan, income: undefined }, "50.00")).toBeNull();
  });
});

describe("goals as life events", () => {
  const goal = (over: Partial<PlanStep>): PlanStep => ({
    kind: "goal",
    action: "goal",
    target: "5000.00",
    ...over,
  });

  it("namesTheEvent", () => {
    expect(lifeEventOf(goal({ eventPreset: "baby" }))?.label).toBe("Baby");
    expect(
      lifeEventOf(goal({ eventPreset: "custom", monthlyCostChange: "50.00" }))
        ?.label,
    ).toBe("Life event");
    // No preset, or one this build doesn't know: the change still makes it a life event.
    expect(lifeEventOf(goal({ monthlyCostChange: "-50.00" }))?.label).toBe(
      "Life event",
    );
    expect(lifeEventOf(goal({ eventPreset: "custom" }))).toBeNull();
    expect(lifeEventOf(goal({}))).toBeNull();
  });

  it("aCostChangeAloneIsAGoalWithNothingToSave", () => {
    expect(isCostChangeOnly(goal({ target: "0.00" }))).toBe(true);
    expect(isCostChangeOnly(goal({ target: "0.50" }))).toBe(false);
    expect(isCostChangeOnly(goal({ target: undefined }))).toBe(false);
    expect(isCostChangeOnly({ kind: "rank", target: "0.00" })).toBe(false);
  });
});

describe("Gold's two targets", () => {
  const gold: PlanStep = {
    kind: "rank",
    rank: "gold",
    target: "9000.00",
    current: "4000.00",
  };
  const after = {
    target: "12600.00",
    eventName: "Move out",
    eventDate: "2027-10-01",
    eventCount: 1,
  };
  const on = { currency: "USD", rank: "Gold", today: "2026-12-31" };

  it("adviceFollowsWhereTheTargetAndTheDateStand", () => {
    expect(dualTarget(gold, after, on).advice).toBe(
      "Build toward $12,600 before Oct 2027, so you're ready when spending goes up.",
    );
    expect(dualTarget(gold, { ...after, eventCount: 2 }, on).advice).toBe(
      "Build toward $12,600. Your first event is in Oct 2027.",
    );
    // The event's day has come.
    expect(dualTarget(gold, after, { ...on, today: "2027-10-01" }).advice).toBe(
      "Build toward $12,600 as your spending goes up.",
    );
    expect(dualTarget({ ...gold, current: "12600.00" }, after, on).advice).toBe(
      "Your emergency fund already covers the higher target.",
    );
    expect(dualTarget(gold, { ...after, target: "5400.00" }, on).advice).toBe(
      "The target comes down once your spending does. Until then, Gold still asks for $9,000.",
    );
  });

  it("todayIsTheHouseholdsDay", () => {
    const late = new Date("2027-01-01T03:00:00Z");
    expect(isoDay(late, "America/Toronto")).toBe("2026-12-31");
    expect(isoDay(late, "UTC")).toBe("2027-01-01");
  });

  it("autoRetiresAfterTwoCompleteCalendarMonths", () => {
    expect(autoRetiresOn("2026-06-15")).toBe("2026-09-01");
    expect(autoRetiresOn("2026-10-15")).toBe("2027-01-01");
    expect(autoRetiresOn("2026-11-30")).toBe("2027-02-01");
    expect(autoRetiresOn("2026-12-01")).toBe("2027-03-01");
    expect(autoRetiresOn("bad")).toBeNull();
  });

  it("staysRetiredMatchesManualAndAutoRules", () => {
    const manual: PlanStep = {
      id: "g1",
      targetDate: "2026-12-01",
      costChangeState: "retired",
      costChangeRetiredOn: "2026-12-05",
    };
    expect(staysRetired(manual, "2026-12-01", "2026-12-31")).toBe(true);
    expect(staysRetired(manual, "2026-12-10", "2026-12-31")).toBe(true);
    expect(staysRetired(manual, "2026-12-31", "2026-12-31")).toBe(true);
    expect(staysRetired(manual, "2027-01-01", "2026-12-31")).toBe(false);

    const auto: PlanStep = {
      id: "g2",
      targetDate: "2026-06-15",
      costChangeState: "retired",
      costChangeAutoRetiresOn: "2026-09-01",
    };
    expect(staysRetired(auto, "2026-09-20", "2026-12-31")).toBe(true);
    expect(staysRetired(auto, "2026-10-01", "2026-12-31")).toBe(false);
    expect(
      staysRetired(
        { ...auto, costChangeState: "active" },
        "2026-06-15",
        "2026-12-31",
      ),
    ).toBe(false);
  });
});
