import { render } from "@testing-library/react";
import { describe, expect, it } from "vitest";
import { RarityHero } from "@/features/ranks/RarityHero";
import type { RanksView } from "@/lib/ranks";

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

const couples = {
  ageBand: "under_35",
  householdType: "single_male",
  unit: "household",
};

describe("RarityHero", () => {
  it("legendLeadsWithWhatTheySavedAndThatTheyNeedNotWork", () => {
    const view: RanksView = {
      rank: "legend",
      currency: "USD",
      ladder: keys.map((key) => ({
        key,
        name: key.replace(/^./, (c) => c.toUpperCase()),
        state: "reached",
        ...(key === "legend" && {
          params: { spendingMultiple: "25" },
          progress: {
            kind: "target",
            current: "1412000.00",
            target: "1200000.00",
            percent: 100,
          },
        }),
      })),
    };
    const { container } = render(
      <RarityHero
        view={view}
        peers={{
          usOnly: false,
          rankShares: {
            group: couples,
            shares: [{ rank: "legend", share: "0.0031" }],
          },
        }}
      />,
    );
    // Your own number first, then what it amounts to, then how many did the same.
    expect(container).toHaveTextContent(
      "You've saved $1,412,000, 25 years of your expenses. About 1 in 323 single men under 35 have done the same.",
    );
    expect(container).toHaveTextContent(
      "You don't have to work anymore. Your savings pay for the life you live.",
    );
    // No row of insignia.
    expect(container.querySelector("[data-earned]")).toBeNull();
  });
});
