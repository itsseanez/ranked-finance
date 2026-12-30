import { describe, expect, it } from "vitest";
import { rankLook, type RankView } from "@/lib/ranks";

/** Silver is held and Gold is in progress; `changes` sets the rest of a rank. */
function looks(changes: Record<string, Partial<RankView>> = {}) {
  const states = {
    silver: "reached",
    gold: "in_progress",
    platinum: "next",
    diamond: "locked",
    master: "locked",
    grandmaster: "locked",
  };
  const ladder: RankView[] = Object.entries(states).map(([key, state]) => ({
    key,
    state,
    ...changes[key],
  }));
  return Object.fromEntries(
    ladder.map((rank) => [rank.key, rankLook(rank, ladder)]),
  );
}

describe("rankLook", () => {
  it("onlyHeldRanksAndTheNextTwoShowTheirColor", () => {
    expect(looks()).toEqual({
      silver: "filled",
      gold: "outline",
      platinum: "outline",
      diamond: "hidden",
      master: "hidden",
      grandmaster: "hidden",
    });
    expect(rankLook(undefined, [])).toBe("hidden");
  });

  it("ranksThatAllComeWithTheOneInProgressShowTheirOutline", () => {
    const withGold = { unlocksWith: "gold" };
    expect(
      looks({ platinum: withGold, diamond: withGold, master: withGold }),
    ).toMatchObject({
      platinum: "outline",
      diamond: "outline",
      master: "outline",
      grandmaster: "hidden",
    });
  });

  // Earning Gold doesn't bring Diamond while Platinum still has work of its own.
  it.each(["gold", "platinum"])(
    "aMetRankAboveAnUnfinishedOneStaysHidden (named %s)",
    (unlocksWith) => {
      expect(
        looks({ diamond: { unlocksWith }, master: { unlocksWith } }),
      ).toMatchObject({
        platinum: "outline",
        diamond: "hidden",
        master: "hidden",
      });
    },
  );

  it("earningGoldShowsTheRanksThatUnlockWithPlatinum", () => {
    const withPlatinum = { unlocksWith: "platinum" };
    expect(
      looks({
        gold: { state: "reached" },
        platinum: { state: "in_progress" },
        diamond: { state: "next", ...withPlatinum },
        master: withPlatinum,
      }),
    ).toMatchObject({
      gold: "filled",
      platinum: "outline",
      diamond: "outline",
      master: "outline",
      grandmaster: "hidden",
    });
  });

  it("aRankHeldBeforeKeepsItsColor", () => {
    expect(looks({ diamond: { unlocked: true } }).diamond).toBe("outline");
  });
});
