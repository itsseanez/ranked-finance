import { describe, expect, it } from "vitest";
import {
  dollarMonthLabel,
  groupChip,
  groupFor,
  groupLabel,
  rarity,
  standing,
  standingText,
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

describe("groupFor", () => {
  it("groupForAboutYouMirrorsTheServer", () => {
    expect(groupFor({}, 2026)).toEqual({
      ageBand: "all",
      householdType: "all",
      unit: "household",
    });
    expect(
      groupFor({ birthYear: 1990, livingSituation: "partner" }, 2026),
    ).toEqual({ ageBand: "35_44", householdType: "couple", unit: "household" });
    expect(
      groupFor(
        { birthYear: 2001, sex: "male", livingSituation: "parents" },
        2026,
      ),
    ).toEqual({
      ageBand: "under_35",
      householdType: "single_male",
      unit: "person",
    });
    expect(
      groupFor({ birthYear: 1950, livingSituation: "other" }, 2026),
    ).toEqual({
      ageBand: "75_plus",
      householdType: "single",
      unit: "household",
    });
    expect(groupFor({ birthYear: 1970 }, 2026)).toEqual({
      ageBand: "55_64",
      householdType: "all",
      unit: "household",
    });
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
