import { describe, expect, it } from "vitest";
import { dateTicks } from "@/features/reports/date-ticks";

function daily(from: string, days: number): string[] {
  const start = new Date(`${from}T00:00:00Z`);
  return Array.from({ length: days }, (_, i) => {
    const d = new Date(start);
    d.setUTCDate(start.getUTCDate() + i);
    return d.toISOString().slice(0, 10);
  });
}

describe("dateTicks", () => {
  it("labels a month by day, once a week from the 1st", () => {
    const { ticks, unit } = dateTicks(daily("2026-12-01", 22));
    expect(unit).toBe("day");
    expect(ticks).toEqual([
      "2026-12-01",
      "2026-12-08",
      "2026-12-15",
      "2026-12-22",
    ]);
  });

  it("labels a quarter on the 1st and 15th of each month", () => {
    const { ticks, unit } = dateTicks(daily("2026-07-01", 92));
    expect(unit).toBe("day");
    expect(ticks).toEqual([
      "2026-07-01",
      "2026-07-15",
      "2026-08-01",
      "2026-08-15",
      "2026-09-01",
      "2026-09-15",
    ]);
  });

  it("labels a longer range on the 1st of every month", () => {
    const { ticks, unit } = dateTicks(daily("2025-12-23", 365));
    expect(unit).toBe("month");
    expect(ticks[0]).toBe("2026-01-01");
    expect(ticks).toContain("2026-06-01");
    expect(ticks.every((d) => d.endsWith("-01"))).toBe(true);
    expect(ticks.length).toBe(12);
  });

  it("has no ticks for no dates", () => {
    expect(dateTicks([]).ticks).toEqual([]);
  });
});
