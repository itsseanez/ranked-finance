import { describe, expect, it } from "vitest";
import {
  paceNames,
  paceRows,
  paceSummary,
  type Pace,
} from "@/features/reports/pace";

const month: Pace = {
  period: "month",
  granularity: "day",
  points: [
    {
      position: 1,
      date: "2026-12-01",
      previousDate: "2026-11-01",
      current: "40.00",
      previous: "100.00",
    },
    {
      position: 2,
      date: "2026-12-02",
      previousDate: "2026-11-02",
      previous: "120.50",
    },
    { position: 3, previousDate: "2026-11-03", previous: "130.00" },
  ],
  through: "2026-12-01",
  currentToDate: "1240.00",
  previousAtSamePoint: "1420.00",
  difference: "-180.00",
  previousFrom: "2026-11-01",
  previousTo: "2026-11-30",
  previousDays: 30,
};

describe("spending running total", () => {
  it("says how far ahead or behind the previous period it is, in its own words", () => {
    expect(paceSummary(month, "USD")).toBe(
      "$1,240 by Dec 1, $180 less than November by then",
    );
    expect(paceSummary({ ...month, difference: "75.50" }, "USD")).toBe(
      "$1,240 by Dec 1, $75.50 more than November by then",
    );
    expect(paceSummary({ ...month, difference: "0.00" }, "USD")).toBe(
      "$1,240 by Dec 1, the same as November by then",
    );
  });

  it("names the previous quarter, year, 12 months, or the days before", () => {
    const quarter = {
      ...month,
      period: "quarter",
      previousFrom: "2026-07-01",
    };
    expect(paceSummary(quarter, "USD")).toContain("less than Q3 by then");
    const year = {
      ...month,
      period: "year",
      granularity: "month",
      through: "2026-12",
      previousFrom: "2025-01-01",
    };
    expect(paceSummary(year, "USD")).toBe(
      "$1,240 by December, $180 less than 2025 by then",
    );
    expect(
      paceSummary(
        { ...year, period: "last_12_months", through: "2026-11" },
        "USD",
      ),
    ).toBe("$1,240 by November, $180 less than the 12 months before by then");
    expect(paceSummary({ ...month, period: "custom" }, "USD")).toContain(
      "less than the 30 days before by then",
    );
  });

  it("leaves out the comparison when there is no previous line", () => {
    expect(
      paceSummary(
        { ...month, previousAtSamePoint: undefined, difference: undefined },
        "USD",
      ),
    ).toBe("$1,240 by Dec 1");
  });

  it("names both lines for the period", () => {
    expect(paceNames("month")).toEqual(["This month", "Last month"]);
    expect(paceNames("year")).toEqual(["This year", "Last year"]);
    expect(paceNames("custom")).toEqual(["This period", "Previous period"]);
    expect(paceNames(undefined)).toEqual(["This period", "Previous period"]);
  });

  it("draws the server's totals and leaves gaps where a line has no value", () => {
    const rows = paceRows(month, "USD");
    expect(rows).toHaveLength(3);
    expect(rows[0]).toMatchObject({
      current: 40,
      previous: 100,
      currentShown: "$40",
      previousShown: "$100",
      dateLabel: "Dec 1",
      previousDateLabel: "Nov 1",
    });
    // After today the current line stops; the axis still names the day.
    expect(rows[1].current).toBeUndefined();
    expect(rows[1].currentShown).toBeUndefined();
    expect(rows[1].previousShown).toBe("$120.50");
    expect(rows[1].dateLabel).toBe("Dec 2");
    // Past the current period's end only the previous day has a name.
    expect(rows[2].dateLabel).toBeUndefined();
    expect(rows[2].axisLabel).toBe("Nov 3");
  });

  it("labels months by month and year", () => {
    const rows = paceRows(
      {
        ...month,
        granularity: "month",
        points: [
          {
            position: 1,
            date: "2026-01",
            previousDate: "2025-01",
            current: "10.00",
            previous: "-5.00",
          },
        ],
      },
      "USD",
    );
    expect(rows[0].dateLabel).toBe("Jan 2026");
    expect(rows[0].previousDateLabel).toBe("Jan 2025");
    expect(rows[0].previous).toBe(-5);
  });
});
