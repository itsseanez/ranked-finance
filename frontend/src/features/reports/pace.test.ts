import { describe, expect, it } from "vitest";
import {
  paceAxis,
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

  it("names both lines by the periods they are, past or current", () => {
    expect(paceNames(month)).toEqual(["December", "November"]);
    expect(
      paceNames({
        ...month,
        through: "2026-10-31",
        previousFrom: "2026-09-01",
      }),
    ).toEqual(["October", "September"]);
    // Across a new year both names get their year.
    expect(
      paceNames({
        ...month,
        through: "2026-01-31",
        previousFrom: "2025-12-01",
      }),
    ).toEqual(["January 2026", "December 2025"]);
    expect(
      paceNames({
        ...month,
        period: "quarter",
        through: "2026-09-30",
        previousFrom: "2026-04-01",
      }),
    ).toEqual(["Q3 2026", "Q2 2026"]);
    expect(
      paceNames({
        ...month,
        period: "year",
        granularity: "month",
        through: "2025-12",
        previousFrom: "2024-01-01",
      }),
    ).toEqual(["2025", "2024"]);
    expect(paceNames({ ...month, period: "last_12_months" })).toEqual([
      "Last 12 months",
      "The 12 months before",
    ]);
    expect(paceNames({ ...month, period: "custom" })).toEqual([
      "This period",
      "Previous period",
    ]);
  });

  it("puts day ticks on calendar days: weekly for a month, the 1st and 15th for a quarter", () => {
    const days = (from: string, count: number) =>
      Array.from({ length: count }, (_, i) => {
        const d = new Date(`${from}T00:00:00`);
        d.setDate(d.getDate() + i);
        const iso = `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, "0")}-${String(d.getDate()).padStart(2, "0")}`;
        return { position: i + 1, date: iso };
      });
    const dec = paceAxis({ ...month, points: days("2026-12-01", 31) });
    expect(dec.ticks).toEqual([1, 8, 15, 22, 29]);
    expect(dec.label(8)).toBe("Dec 8");
    const q4 = paceAxis({
      ...month,
      period: "quarter",
      points: [...days("2026-10-01", 92), { position: 93 }],
    });
    expect(q4.ticks.map(q4.label)).toEqual([
      "Oct 1",
      "Oct 15",
      "Nov 1",
      "Nov 15",
      "Dec 1",
      "Dec 15",
    ]);
    expect(q4.label(93)).toBe("");
  });

  it("labels every month on a monthly chart", () => {
    const axis = paceAxis({
      ...month,
      period: "year",
      granularity: "month",
      points: [
        { position: 1, date: "2026-01" },
        { position: 2, date: "2026-02" },
        { position: 3, date: "2026-03" },
      ],
    });
    expect(axis.ticks).toEqual([1, 2, 3]);
    expect(axis.label(2)).toBe("Feb");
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
    expect(rows[2].previousDateLabel).toBe("Nov 3");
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
