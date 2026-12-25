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
  it("everyRankHasASolidBannerWhiteTextCanBeReadOn", async () => {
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
      const banner = rankBanners[key];
      expect(banner, key).toMatch(/^#[0-9a-f]{6}$/i);
      // The banner's text is white; WCAG AA needs 4.5:1. Deep enough that the insignia stands out.
      expect(contrastRatio(banner, "#FFFFFF"), key).toBeGreaterThanOrEqual(10);
    }
  });
});
