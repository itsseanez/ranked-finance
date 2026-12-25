import { describe, expect, it } from "vitest";
import { rankLook } from "@/lib/ranks";

describe("rankLook", () => {
  it("aRankOutOfReachHidesItsColor", () => {
    expect(rankLook({ state: "locked" })).toBe("hidden");
    expect(rankLook(undefined)).toBe("hidden");
  });

  it("theRanksComingUpShowTheirOutline", () => {
    expect(rankLook({ state: "in_progress" })).toBe("outline");
    expect(rankLook({ state: "next" })).toBe("outline");
  });

  it("aRankThatUnlocksWithAnotherOrIsHeldIsFilledIn", () => {
    expect(rankLook({ state: "locked", unlocksWith: "gold" })).toBe("filled");
    expect(rankLook({ state: "reached" })).toBe("filled");
  });

  it("aRankHeldBeforeKeepsItsColor", () => {
    expect(rankLook({ state: "locked", unlocked: true })).toBe("outline");
  });
});
