import { render } from "@testing-library/react";
import { describe, expect, it } from "vitest";
import { RarityHero } from "@/features/ranks/RarityHero";
import type { PeersView } from "@/lib/peers";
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
      "You've saved $1,412,000, 29 years of your expenses. About 1 in 323 single men under 35 have done the same.",
    );
    expect(container).toHaveTextContent(
      "You don't have to work anymore. Your savings pay for the life you live.",
    );
    // No row of insignia.
    expect(container.querySelector("[data-earned]")).toBeNull();
  });
});

describe("RarityHero at risk", () => {
  const legend: RanksView = {
    rank: "legend",
    currency: "USD",
    ladder: [
      { key: "legend", name: "Legend", params: { spendingMultiple: "25" } },
    ],
  };
  const freed = "You don't have to work anymore.";

  it("dropsWhatTheRankFreesYouToDoWhileItIsAtRisk", () => {
    const { container, rerender } = render(
      <RarityHero view={legend} peers={undefined} />,
    );
    expect(container).toHaveTextContent(freed);

    rerender(
      <RarityHero
        view={{ ...legend, atRisk: { rank: "legend", daysLeft: 20 } }}
        peers={undefined}
      />,
    );
    expect(container).toHaveTextContent("Legend");
    expect(container).not.toHaveTextContent(freed);
  });
});

describe("RarityHero depth", () => {
  const allUs = { ageBand: "all", householdType: "all", unit: "household" };
  const legend = (current: string): RanksView => ({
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
          current,
          target: "1200000.00",
          percent: 100,
        },
      }),
    })),
  });
  const steps = (values: number[]) =>
    values.map((value) => ({ value, share: String(1 / (value * 33)) }));
  const peers = (
    values: number[],
    extra: Record<string, unknown> = {},
  ): PeersView =>
    ({
      usOnly: false,
      rankShares: {
        group: couples,
        shares: [{ rank: "legend", share: "0.0031" }],
        depth: [{ rank: "legend", group: allUs, steps: steps(values) }],
        ...extra,
      },
    }) as PeersView;
  const saved76 = "3656798.04";

  it("namesTheStepAndTheDepthGroup", () => {
    const { container } = render(
      <RarityHero view={legend(saved76)} peers={peers([25, 60, 76, 100])} />,
    );
    expect(container).toHaveTextContent(
      "You've saved $3,656,798, 76 years of your expenses. About 1 in 2,508 U.S. households hold Legend with 76 years or more.",
    );
    expect(container).not.toHaveTextContent("have done the same");
  });

  it("saysFewerThanPastTheFloor", () => {
    const { container } = render(
      <RarityHero view={legend(saved76)} peers={peers([25, 60])} />,
    );
    expect(container).toHaveTextContent(
      "Fewer than 1 in 1,980 U.S. households hold Legend with 76 years or more.",
    );
  });

  it("fallsBackToTheFlooredShareWithItsOwnGroup", () => {
    const { container } = render(
      <RarityHero
        view={legend(saved76)}
        peers={{
          usOnly: false,
          rankShares: {
            group: couples,
            shares: [
              {
                rank: "legend",
                share: "0.0031",
                group: {
                  ageBand: "under_35",
                  householdType: "all",
                  unit: "household",
                },
              },
            ],
          },
        }}
      />,
    );
    expect(container).toHaveTextContent(
      "76 years of your expenses. About 1 in 323 of all households under 35 have done the same.",
    );
  });

  it("showsTheSavedLineAloneWithNoShareAtAll", () => {
    const { container } = render(
      <RarityHero
        view={legend(saved76)}
        peers={{ usOnly: false, rankShares: { group: couples, shares: [] } }}
      />,
    );
    expect(container).toHaveTextContent(
      "You've saved $3,656,798, 76 years of your expenses.",
    );
    expect(container).not.toHaveTextContent("households");
  });

  it("showsNoPeerLineForCanada", () => {
    const { container } = render(
      <RarityHero
        view={legend(saved76)}
        peers={{ ...peers([25, 60, 76, 100]), usOnly: true }}
      />,
    );
    expect(container).not.toHaveTextContent("hold Legend");
    expect(container).not.toHaveTextContent("have done the same");
  });

  it("readsAYearForTheFirstStepAndPercentKeepsAll", () => {
    const diamond: RanksView = {
      rank: "diamond",
      currency: "USD",
      ladder: keys.map((key) => ({
        key,
        name: key.replace(/^./, (c) => c.toUpperCase()),
        state: "reached",
        ...(key === "diamond" && {
          params: { spendingMultiple: "1" },
          progress: {
            kind: "target",
            current: "60000.00",
            target: "48000.00",
            percent: 100,
          },
        }),
      })),
    };
    const { container } = render(
      <RarityHero
        view={diamond}
        peers={
          {
            usOnly: false,
            rankShares: {
              group: couples,
              shares: [],
              depth: [
                {
                  rank: "diamond",
                  group: allUs,
                  steps: [
                    { value: 1, share: "0.62" },
                    { value: 3, share: "0.3" },
                  ],
                },
              ],
            },
          } as PeersView
        }
      />,
    );
    expect(container).toHaveTextContent(
      "About 62% of all U.S. households hold Diamond with a year or more.",
    );
  });

  const holding = (
    rank: string,
    spendingMultiple: string,
    current: string,
    target: string,
  ): RanksView => ({
    rank,
    currency: "USD",
    ladder: keys.map((key) => ({
      key,
      name: key.replace(/^./, (c) => c.toUpperCase()),
      state: "reached",
      ...(key === rank && {
        params: { spendingMultiple },
        progress: { kind: "target", current, target, percent: 91 },
      }),
    })),
  });
  const depthOf = (
    rank: string,
    group: typeof allUs,
    steps: { value: number; share: string; group?: typeof allUs }[],
  ): PeersView => ({
    usOnly: false,
    rankShares: {
      group: couples,
      shares: [],
      depth: [{ rank, group, steps }],
    },
  });

  // A grace period: still holding the rank with under a year saved. The figure is for the rank's
  // lowest step, in years, never the saved line's months.
  it("aDiamondAtElevenMonthsReadsAYearOrMore", () => {
    const { container } = render(
      <RarityHero
        view={holding("diamond", "1", "44000.00", "48000.00")}
        peers={depthOf("diamond", allUs, [
          { value: 1, share: "0.19" },
          { value: 2, share: "0.17" },
        ])}
      />,
    );
    expect(container).toHaveTextContent(
      "You've saved $44,000, 11 months of your expenses. About 1 in 5 U.S. households hold Diamond with a year or more.",
    );
  });

  it("aMasterAtElevenMonthsReadsThreeYearsOrMore", () => {
    const { container } = render(
      <RarityHero
        view={holding("master", "3", "44000.00", "144000.00")}
        peers={depthOf("master", allUs, [
          { value: 3, share: "0.1" },
          { value: 4, share: "0.09" },
        ])}
      />,
    );
    expect(container).toHaveTextContent(
      "You've saved $44,000, 11 months of your expenses. About 1 in 10 U.S. households hold Master with 3 years or more.",
    );
  });

  it("aGrandmasterPastTheirGroupsStepsNamesTheWiderGroupExactly", () => {
    const { container } = render(
      <RarityHero
        view={holding("grandmaster", "10", "960000.00", "480000.00")}
        peers={depthOf(
          "grandmaster",
          { ageBand: "under_35", householdType: "all", unit: "household" },
          [
            { value: 10, share: "0.00297" },
            { value: 20, share: "0.06145", group: allUs },
          ],
        )}
      />,
    );
    expect(container).toHaveTextContent(
      "You've saved $960,000, 20 years of your expenses. About 1 in 16 U.S. households hold Grandmaster with 20 years or more.",
    );
  });
});
