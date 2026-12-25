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
});

describe("rank banners", () => {
  it("everyRankHasALightAndADarkBannerItsTextCanBeReadOn", async () => {
    const { rankBanners } = await import("@/lib/ranks");
    const { contrastRatio } = await import("@/components/category-icons");
    const keys = [
      "iron",
      "bronze",
      "silver",
      "gold",
      "platinum",
      "diamond",
      "master",
      "grandmaster",
      "legend",
    ];
    for (const key of keys) {
      const { light, dark } = rankBanners[key];
      // Light mode: dark text on a pale tint. Dark mode: white text on a deep tone. Both well past
      // WCAG AA (4.5:1), so the insignia stands out too.
      expect(
        contrastRatio(light, "#0A0A0A"),
        `${key} light`,
      ).toBeGreaterThanOrEqual(10);
      expect(
        contrastRatio(dark, "#FFFFFF"),
        `${key} dark`,
      ).toBeGreaterThanOrEqual(10);
    }
  });
});

describe("rank accent", () => {
  it("isEachRanksColorWithGoldForLegendAndIronsGreyWithNone", async () => {
    const { rankAccent, rankColors } = await import("@/lib/ranks");
    expect(rankAccent("gold")).toBe(rankColors.gold);
    // Legend's insignia is cream and antique gold, so its ring is gold, not its ink color.
    expect(rankAccent("legend")).toBe("#B8913F");
    expect(rankAccent(null)).toBe("var(--color-medal-iron)");
    expect(rankAccent(undefined)).toBe("var(--color-medal-iron)");
  });
});

describe("expense-based ranks", () => {
  it("areTheRanksMeasuredAgainstEachHouseholdsOwnExpenses", async () => {
    const { scaledToExpenses } = await import("@/lib/ranks");
    for (const key of ["gold", "diamond", "master", "grandmaster", "legend"])
      expect(scaledToExpenses(key), key).toBe(true);
    for (const key of ["iron", "bronze", "silver", "platinum", null])
      expect(scaledToExpenses(key), String(key)).toBe(false);
  });
});
