import { describe, expect, it } from "vitest";
import { text } from "@/features/home/text";
import type { RankView, RanksView } from "@/lib/ranks";

const gold: RankView = {
  key: "gold",
  name: "Gold",
  state: "in_progress",
  progress: {
    kind: "target",
    current: "8400.00",
    target: "10000.00",
    percent: 84,
  },
};
const view = (over: Partial<RanksView>): RanksView => ({
  currency: "USD",
  ladder: [
    { key: "iron", name: "Iron", state: "reached" },
    { key: "silver", name: "Silver", state: "reached" },
    gold,
  ],
  ...over,
});

describe("headline", () => {
  it("saysUnrankedForANewUser", () => {
    const v = view({
      rank: undefined,
      ladder: [
        {
          key: "iron",
          name: "Iron",
          state: "in_progress",
          progress: { kind: "none" },
        },
      ],
    });
    expect(text.ranks.headlineFor(v)).toBe("Unranked · next: Iron");
  });

  it("showsThePercentToTheNextRank", () => {
    expect(text.ranks.headlineFor(view({ rank: "silver" }))).toBe(
      "Silver · 84% to Gold",
    );
  });

  it("showsTheReasonInsteadOfZeroPercent", () => {
    const platinum: RankView = {
      key: "platinum",
      name: "Platinum",
      state: "in_progress",
      lockedReason: "needs_income",
      progress: {
        kind: "target",
        current: "0.00",
        target: "3000.00",
        percent: 0,
      },
    };
    const v = view({
      rank: "gold",
      ladder: [{ key: "gold", name: "Gold", state: "reached" }, platinum],
    });
    expect(text.ranks.headlineFor(v)).toBe("Gold · next: Platinum");
    expect(text.ranks.requirement(platinum, "USD")).toBe(
      "Needs income last month to measure investing",
    );
  });
});
