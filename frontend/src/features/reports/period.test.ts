import { describe, expect, it } from "vitest";
import {
  CURRENT_MONTH,
  isAfterToday,
  isCurrentPeriod,
  periodLabel,
  rangeOf,
  resolveLegacy,
  stepPeriod,
  switchUnit,
  type ShownPeriod,
} from "@/features/reports/period";

const TODAY = "2026-12-22";
const at = (unit: "month" | "quarter" | "year", value: string | null) =>
  ({ kind: "period", unit, at: value }) as ShownPeriod;

describe("report periods", () => {
  it("sendsTheServerARangeKeyForEachPeriod", () => {
    expect(rangeOf(CURRENT_MONTH)).toBe("this_month");
    expect(rangeOf(at("quarter", null))).toBe("this_quarter");
    expect(rangeOf(at("year", null))).toBe("ytd");
    expect(rangeOf(at("month", "2026-11"))).toBe("month:2026-11");
    expect(rangeOf(at("quarter", "2026-Q3"))).toBe("quarter:2026-Q3");
    expect(rangeOf(at("year", "2025"))).toBe("year:2025");
    expect(
      rangeOf({ kind: "custom", from: "2026-12-01", to: "2026-12-22" }),
    ).toBe("custom:2026-12-01..2026-12-22");
    expect(rangeOf({ kind: "legacy", range: "last_12_months" })).toBe(
      "last_12_months",
    );
  });

  it("labelsEachUnit", () => {
    expect(periodLabel(at("month", "2026-12"), TODAY)).toBe("December 2026");
    expect(periodLabel(at("quarter", "2026-Q4"), TODAY)).toBe("Q4 2026");
    expect(periodLabel(at("year", "2026"), TODAY)).toBe("2026");
    // The current period is named from the server's today.
    expect(periodLabel(CURRENT_MONTH, TODAY)).toBe("December 2026");
    expect(periodLabel(at("quarter", null), "2027-02-03")).toBe("Q1 2027");
    expect(periodLabel(CURRENT_MONTH, undefined)).toBe("");
  });

  it("stepsBackAndForthAcrossYearBoundaries", () => {
    expect(stepPeriod(CURRENT_MONTH, -1, TODAY)).toEqual(
      at("month", "2026-11"),
    );
    expect(stepPeriod(at("month", "2026-01"), -1, TODAY)).toEqual(
      at("month", "2025-12"),
    );
    expect(stepPeriod(at("quarter", "2026-Q1"), -1, TODAY)).toEqual(
      at("quarter", "2025-Q4"),
    );
    expect(stepPeriod(at("year", null), -1, TODAY)).toEqual(at("year", "2025"));
    // Stepping forward onto the current period comes back to "current".
    expect(stepPeriod(at("month", "2026-11"), 1, TODAY)).toEqual(CURRENT_MONTH);
    expect(stepPeriod(at("quarter", "2025-Q4"), 1, TODAY)).toEqual(
      at("quarter", "2026-Q1"),
    );
  });

  it("knowsTheCurrentPeriod", () => {
    expect(isCurrentPeriod(CURRENT_MONTH, TODAY)).toBe(true);
    expect(isCurrentPeriod(at("month", "2026-12"), TODAY)).toBe(true);
    expect(isCurrentPeriod(at("month", "2026-11"), TODAY)).toBe(false);
    expect(isCurrentPeriod(at("quarter", "2026-Q4"), TODAY)).toBe(true);
    expect(isCurrentPeriod(at("year", "2025"), TODAY)).toBe(false);
  });

  it("knowsAPeriodAfterToday", () => {
    expect(isAfterToday(at("month", "2027-01"), TODAY)).toBe(true);
    expect(isAfterToday(at("year", "2099"), TODAY)).toBe(true);
    expect(isAfterToday(at("month", "2026-12"), TODAY)).toBe(false);
    expect(isAfterToday(at("quarter", "2026-Q4"), TODAY)).toBe(false);
    expect(isAfterToday(CURRENT_MONTH, TODAY)).toBe(false);
    expect(
      isAfterToday(
        { kind: "custom", from: "2026-01-01", to: "2026-02-01" },
        TODAY,
      ),
    ).toBe(false);
  });

  it("switchingUnitsKeepsThePeriodHoldingTheStart", () => {
    // December 2026 → Q4 2026 → 2026 → back to the current month.
    const quarter = switchUnit(CURRENT_MONTH, "quarter", TODAY);
    expect(quarter).toEqual(at("quarter", null));
    expect(periodLabel(quarter, TODAY)).toBe("Q4 2026");
    const year = switchUnit(quarter, "year", TODAY);
    expect(year).toEqual(at("year", null));
    expect(periodLabel(year, TODAY)).toBe("2026");
    expect(switchUnit(year, "month", TODAY)).toEqual(CURRENT_MONTH);

    // A past month goes to its quarter and year.
    expect(switchUnit(at("month", "2025-05"), "quarter", TODAY)).toEqual(
      at("quarter", "2025-Q2"),
    );
    expect(switchUnit(at("month", "2025-05"), "year", TODAY)).toEqual(
      at("year", "2025"),
    );
  });

  it("aPastYearOpensOnItsDecember", () => {
    expect(switchUnit(at("year", "2025"), "month", TODAY)).toEqual(
      at("month", "2025-12"),
    );
    expect(switchUnit(at("year", "2025"), "quarter", TODAY)).toEqual(
      at("quarter", "2025-Q4"),
    );
    // A past quarter opens on its last month, like a year.
    expect(switchUnit(at("quarter", "2026-Q2"), "month", TODAY)).toEqual(
      at("month", "2026-06"),
    );
    // The current year and quarter open on the current month.
    expect(switchUnit(at("year", "2026"), "month", TODAY)).toEqual(
      CURRENT_MONTH,
    );
    expect(switchUnit(at("quarter", "2026-Q4"), "month", TODAY)).toEqual(
      CURRENT_MONTH,
    );
  });

  it("aCustomRangeSwitchesToThePeriodHoldingItsStart", () => {
    const custom: ShownPeriod = {
      kind: "custom",
      from: "2026-03-15",
      to: "2026-05-01",
    };
    expect(switchUnit(custom, "month", TODAY)).toEqual(at("month", "2026-03"));
    expect(switchUnit(custom, "quarter", TODAY)).toEqual(
      at("quarter", "2026-Q1"),
    );
    expect(switchUnit(custom, "year", TODAY)).toEqual(at("year", null));
  });

  it("resolvesOldPresetsFromTheServersDates", () => {
    expect(
      resolveLegacy(
        { kind: "legacy", range: "last_month" },
        "2026-11-01",
        "2026-11-30",
      ),
    ).toEqual(at("month", "2026-11"));
    expect(
      resolveLegacy(
        { kind: "legacy", range: "last_12_months" },
        "2025-12-01",
        "2026-11-30",
      ),
    ).toEqual({ kind: "custom", from: "2025-12-01", to: "2026-11-30" });
  });
});
