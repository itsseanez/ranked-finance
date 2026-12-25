import { describe, expect, it } from "vitest";
import {
  dollarMonthLabel,
  groupChip,
  groupChips,
  depthFor,
  groupLabel,
  rarity,
  rarityAmount,
  rankShareFor,
  standing,
  standingText,
  type PeersView,
} from "@/lib/peers";

describe("rarity", () => {
  it("rarityOneInUnderHalf", () => {
    expect(rarity("0.21500")).toEqual({ kind: "oneIn", n: 5 });
  });

  it("rarityPercentAtHalfAndAbove", () => {
    expect(rarity("0.50000")).toEqual({ kind: "percent", percent: 50 });
    expect(rarity("0.83371")).toEqual({ kind: "percent", percent: 83 });
  });
});

describe("rarityAmount", () => {
  it("fewerNeverOverclaimsThroughRounding", () => {
    // 1 / 0.152 is 6.58: "fewer than 1 in 7" would be false, since 0.152 is more than 1 in 7.
    expect(rarityAmount("0.15200", true)).toBe("fewer than 1 in 6");
    expect(rarityAmount("0.20000", true)).toBe("fewer than 1 in 5");
    expect(rarityAmount("0.15200")).toBe("about 1 in 7");
  });

  it("fewerSurvivesFloatDust", () => {
    // 1 / 0.00032 is 3124.9999999999995 in floats.
    expect(rarityAmount("0.00032", true)).toBe("fewer than 1 in 3,125");
  });
});

describe("standing", () => {
  it("standingCaps", () => {
    expect(standing(99)).toEqual({ kind: "higher", percent: 99 });
    expect(standing(0)).toEqual({ kind: "lower", percent: 99 });
    expect(standing(1)).toEqual({ kind: "higher", percent: 1 });
    expect(standing(41)).toEqual({ kind: "higher", percent: 41 });
    // 100 is never returned, even if a value above 99 ever came in.
    expect(standing(100).percent).toBe(99);
  });
});

describe("groupLabel", () => {
  it("groupLabelAllHouseholds", () => {
    expect(
      groupLabel({ ageBand: "all", householdType: "all", unit: "household" }),
    ).toBe("all U.S. households");
    expect(
      groupLabel({ ageBand: "35_44", householdType: "all", unit: "household" }),
    ).toBe("all households 35–44");
    expect(
      groupChip({ ageBand: "all", householdType: "all", unit: "household" }),
    ).toBe("All U.S. households");
  });

  it("groupLabelHouseholdTypes", () => {
    expect(
      groupLabel({
        ageBand: "35_44",
        householdType: "couple",
        unit: "household",
      }),
    ).toBe("couples 35–44");
    expect(
      groupLabel({
        ageBand: "under_35",
        householdType: "single_female",
        unit: "household",
      }),
    ).toBe("single women under 35");
    expect(
      groupLabel({
        ageBand: "75_plus",
        householdType: "single",
        unit: "household",
      }),
    ).toBe("singles 75 and over");
    expect(
      groupChip({
        ageBand: "35_44",
        householdType: "couple",
        unit: "household",
      }),
    ).toBe("Couples, 35–44");
  });

  it("groupLabelPersonUnit", () => {
    expect(
      groupLabel({
        ageBand: "under_35",
        householdType: "single_male",
        unit: "person",
      }),
    ).toBe("single men under 35 living with parents");
    expect(
      groupChip({
        ageBand: "under_35",
        householdType: "single_male",
        unit: "person",
      }),
    ).toBe("Single men, under 35, living with parents");
  });
});

describe("dollarMonthLabel", () => {
  it("dollarMonthNeverShiftsWithTheTimeZone", () => {
    // A plain date: the first of November is November everywhere, even west of UTC.
    expect(dollarMonthLabel("2026-11-01", "en-US")).toBe("November 2026");
  });
});

describe("standingText", () => {
  const couples = {
    ageBand: "35_44",
    householdType: "couple",
    unit: "household",
  };
  const s = (kind: "none" | "less" | "more", percent: number) => ({
    kind,
    percent,
    median: "0.00",
  });

  it("none", () => {
    expect(standingText(s("none", 30), "debt", couples)).toBe(
      "No debt, like 30% of couples 35–44",
    );
    expect(standingText(s("none", 30), "assets", couples)).toBe(
      "None yet, like 30% of couples 35–44",
    );
  });

  it("less", () => {
    expect(standingText(s("less", 80), "debt", couples)).toBe(
      "Less debt than about 80% of couples 35–44",
    );
    expect(standingText(s("less", 80), "assets", couples)).toBe(
      "Less than about 80% of couples 35–44",
    );
  });

  it("more", () => {
    expect(standingText(s("more", 72), "assets", couples)).toBe(
      "More than about 72% of couples 35–44",
    );
    expect(standingText(s("more", 72), "debt", couples)).toBe(
      "More debt than about 72% of couples 35–44",
    );
  });

  it("ratio", () => {
    expect(standingText(s("less", 60), "ratio", couples)).toBe(
      "Lower than about 60% of couples 35–44",
    );
    expect(standingText(s("more", 60), "ratio", couples)).toBe(
      "Higher than about 60% of couples 35–44",
    );
    expect(standingText(s("none", 30), "ratio", couples)).toBe(
      "None, like 30% of couples 35–44",
    );
  });
});

describe("groupChips", () => {
  it("splitsTheGroupIntoItsParts", () => {
    expect(
      groupChips({
        ageBand: "under_35",
        householdType: "single_male",
        unit: "person",
      }),
    ).toEqual(["Single men", "Under 35", "Living with parents"]);
    expect(
      groupChips({
        ageBand: "35_44",
        householdType: "couple",
        unit: "household",
      }),
    ).toEqual(["Couples", "35–44"]);
    expect(
      groupChips({ ageBand: "all", householdType: "all", unit: "household" }),
    ).toEqual(["All U.S. households"]);
  });
});

const group = {
  ageBand: "under_35",
  householdType: "single_male",
  unit: "household",
};
const wider = { ageBand: "under_35", householdType: "all", unit: "household" };
const allUs = { ageBand: "all", householdType: "all", unit: "household" };
const legendSteps = [
  { value: 25, share: "0.0100" },
  { value: 60, share: "0.0004" },
  { value: 76, share: "0.0002" },
  { value: 100, share: "0.0001" },
];
const peersWith = (
  steps: { value: number; share: string; group?: typeof allUs }[],
  rank = "legend",
) =>
  ({
    usOnly: false,
    rankShares: {
      group,
      shares: [],
      depth: [{ rank, group: allUs, steps }],
    },
  }) as PeersView;

describe("rankShareFor", () => {
  it("namesTheSharesOwnGroupWhenItFellBack", () => {
    const peers = {
      usOnly: false,
      rankShares: {
        group,
        shares: [
          { rank: "gold", share: "0.21", group: wider },
          { rank: "silver", share: "0.40" },
          { rank: "bronze", share: "0" },
        ],
      },
    } as PeersView;
    expect(rankShareFor(peers, "gold")).toEqual({
      share: "0.21",
      group: wider,
    });
    expect(rankShareFor(peers, "silver")).toEqual({ share: "0.40", group });
    expect(rankShareFor(peers, "bronze")).toBeUndefined();
    expect(rankShareFor(peers, "legend")).toBeUndefined();
  });
});

describe("depthFor", () => {
  const years = (value: number) => ({ value, unit: "years" as const });
  it("pickTheHouseholdsStep", () => {
    expect(depthFor(peersWith(legendSteps), "legend", years(76))).toEqual({
      share: "0.0002",
      group: allUs,
      step: 76,
      unit: "years",
      fewer: false,
    });
  });
  it("aStepNamesItsOwnGroup", () => {
    const steps = [
      { value: 10, share: "0.0030" },
      { value: 20, share: "0.0615", group: wider },
    ];
    const peers = peersWith(steps, "grandmaster");
    expect(depthFor(peers, "grandmaster", years(10))).toMatchObject({
      group: allUs,
      fewer: false,
    });
    expect(depthFor(peers, "grandmaster", years(20))).toMatchObject({
      share: "0.0615",
      group: wider,
      fewer: false,
    });
    // Past every supported step, the highest one stands in with the group it was measured in.
    expect(depthFor(peers, "grandmaster", years(24))).toMatchObject({
      share: "0.0615",
      group: wider,
      step: 24,
      fewer: true,
    });
  });
  it("aboveTheTopStepUsesTheTop", () => {
    const r = depthFor(peersWith(legendSteps), "legend", years(120));
    expect(r).toMatchObject({ share: "0.0001", step: 100, fewer: false });
  });
  it("belowTheLowestStepUsesTheLowest", () => {
    const r = depthFor(peersWith(legendSteps), "legend", years(10));
    expect(r).toMatchObject({ share: "0.0100", step: 25, fewer: false });
  });
  it("pastTheFloorSaysFewerThan", () => {
    const r = depthFor(peersWith(legendSteps.slice(0, 2)), "legend", years(76));
    expect(r).toMatchObject({ share: "0.0004", step: 76, fewer: true });
  });
  it("capsGoldAtThirtySixMonths", () => {
    const steps = [3, 6, 36].map((value) => ({ value, share: "0.2" }));
    const r = depthFor(peersWith(steps, "gold"), "gold", {
      value: 50,
      unit: "months",
    });
    expect(r).toMatchObject({ step: 36, unit: "months", fewer: false });
  });
  it("neverReadsMonthsAsYears", () => {
    const steps = [
      { value: 1, share: "0.3" },
      { value: 3, share: "0.1" },
    ];
    const r = depthFor(peersWith(steps, "diamond"), "diamond", {
      value: 11,
      unit: "months",
    });
    expect(r).toMatchObject({
      step: 1,
      unit: "years",
      share: "0.3",
      fewer: false,
    });
  });
  it("noDepthIsUndefined", () => {
    expect(
      depthFor(peersWith(legendSteps), "master", years(5)),
    ).toBeUndefined();
    expect(depthFor(undefined, "legend", years(5))).toBeUndefined();
  });
});
