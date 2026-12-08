import { describe, expect, it } from "vitest";
import { percentTo, type RanksView } from "@/lib/ranks";

const ladder = (
  nextProgress: NonNullable<RanksView["ladder"]>[number]["progress"],
) => ({
  rank: "silver",
  ladder: [
    { key: "iron", name: "Iron", state: "reached" },
    { key: "bronze", name: "Bronze", state: "reached" },
    { key: "silver", name: "Silver", state: "reached" },
    { key: "gold", name: "Gold", state: "in_progress", progress: nextProgress },
    { key: "platinum", name: "Platinum", state: "locked" },
  ],
});

describe("percentTo", () => {
  it("percentToUsesTheNextRanksProgress", () => {
    const view = ladder({
      kind: "target",
      current: "8200.00",
      target: "10000.00",
      percent: 82,
    });
    expect(percentTo(view)).toBe(82);
  });

  it("noPercentForRemainingProgress", () => {
    const view = ladder({ kind: "remaining", count: 2, amount: "3200.00" });
    expect(percentTo(view)).toBeNull();
  });

  it("noPercentForPartsProgress", () => {
    const view = ladder({
      kind: "parts",
      debt: { kind: "remaining", count: 1, amount: "12000.00" },
      invested: {
        kind: "target",
        current: "2000.00",
        target: "3000.00",
        percent: 67,
      },
    });
    expect(percentTo(view)).toBeNull();
  });

  // A rank that is met and being earned shows its day count, never "100% to Gold".
  it("noPercentForARankBeingEarned", () => {
    const met = ladder({
      kind: "target",
      current: "12000.00",
      target: "10000.00",
      percent: 100,
    });
    const view: RanksView = {
      ...met,
      ladder: met.ladder.map((r) =>
        r.key === "gold" ? { ...r, earnDays: 14, earningDays: 6 } : r,
      ),
    };
    expect(percentTo(view)).toBeNull();
  });
});
