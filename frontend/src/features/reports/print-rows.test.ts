import { describe, expect, it } from "vitest";
import { printRows } from "@/features/reports/print-rows";

/** One point per day from `from` for `days` days. */
function daily(from: string, days: number) {
  const start = new Date(`${from}T00:00:00Z`);
  return Array.from({ length: days }, (_, i) => {
    const d = new Date(start);
    d.setUTCDate(start.getUTCDate() + i);
    return { date: d.toISOString().slice(0, 10) };
  });
}

describe("printRows", () => {
  it("keeps every day of a month", () => {
    const points = daily("2026-11-01", 30);
    expect(printRows(points)).toEqual(points);
  });

  it("keeps one row a week, plus the last day, for a quarter", () => {
    const points = daily("2026-07-01", 92);
    const rows = printRows(points);
    expect(rows[0].date).toBe("2026-07-01");
    expect(rows[1].date).toBe("2026-07-08");
    expect(rows.at(-1)?.date).toBe("2026-09-30");
    expect(rows.length).toBe(14); // days 1, 8, … 92: the 92nd day falls on a weekly step
  });

  it("keeps each month's last day, plus the first day, for a year", () => {
    const points = daily("2026-01-01", 356); // through Dec 22
    const rows = printRows(points).map((p) => p.date);
    expect(rows[0]).toBe("2026-01-01");
    expect(rows[1]).toBe("2026-01-31");
    expect(rows).toContain("2026-02-28");
    expect(rows.at(-1)).toBe("2026-12-22"); // the current month ends today
    expect(rows.length).toBe(13);
  });

  it("works on points that are already monthly", () => {
    const points = [
      { date: "2024-01-31" },
      { date: "2024-02-29" },
      { date: "2024-03-31" },
    ];
    expect(printRows(points)).toEqual(points);
  });

  it("keeps nothing for no points", () => {
    expect(printRows([])).toEqual([]);
  });
});
