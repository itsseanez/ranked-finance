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
      "You don't have to work anymore. You lived like no one else, so now you can live and give like no one else.",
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

  describe("whileTheHeldRankIsBelowItsBar", () => {
    type Progress = NonNullable<
      NonNullable<RanksView["ladder"]>[number]["progress"]
    >;
    const params: Record<string, Record<string, string>> = {
      silver: { maxApr: "8" },
      gold: { spendingMonths: "3" },
      platinum: { coverBelowApr: "8" },
      diamond: { spendingMultiple: "1" },
      master: { spendingMultiple: "3" },
      grandmaster: { spendingMultiple: "10" },
      legend: { spendingMultiple: "25" },
    };
    const years = (saved: number, bar: number): Progress => ({
      kind: "target",
      current: String(saved * 100000),
      target: String(bar * 100000),
    });
    const debts = (count: number): Progress => ({
      kind: "remaining",
      count,
      amount: "900.00",
    });
    /** Legend held with this many years saved, everything else met unless said otherwise. */
    const legendWith = (
      saved: number,
      extra: Record<string, Progress> = {},
    ): RanksView => {
      const progress: Record<string, Progress> = {
        silver: debts(0),
        gold: { kind: "target", current: "30000", target: "15000" },
        platinum: debts(0),
        diamond: years(saved, 1),
        master: years(saved, 3),
        grandmaster: years(saved, 10),
        legend: years(saved, 25),
        ...extra,
      };
      return {
        rank: "legend",
        currency: "USD",
        atRisk: { rank: "legend", daysLeft: 20 },
        ladder: keys.map((key) => ({
          key,
          name: key.replace(/^./, (c) => c.toUpperCase()),
          params: params[key],
          progress: progress[key],
        })),
      };
    };
    const survey: PeersView = {
      usOnly: false,
      rankShares: {
        group: allUs,
        shares: [
          { rank: "silver", share: "0.5" },
          { rank: "platinum", share: "0.25" },
          { rank: "legend", share: "0.048" },
        ],
        depth: [
          { rank: "gold", group: allUs, steps: [{ value: 6, share: "0.2" }] },
          { rank: "master", group: allUs, steps: [{ value: 6, share: "0.1" }] },
          {
            rank: "legend",
            group: allUs,
            steps: [{ value: 30, share: "0.04" }],
          },
        ],
      },
    };
    const rendered = (view: RanksView) =>
      render(<RarityHero view={view} peers={survey} />).container;

    const slippedGold: Progress = {
      kind: "target",
      current: "100",
      target: "15000",
    };
    const atRiskFrom = (view: RanksView, causeRank: string): RanksView => ({
      ...view,
      atRisk: { rank: view.rank, causeRank, daysLeft: 20 },
    });

    it("comparesWithTheRankYouWouldFallTo", () => {
      const banner = rendered(
        atRiskFrom(legendWith(6, { gold: slippedGold }), "gold"),
      );
      expect(banner).toHaveTextContent("How rare you are");
      expect(banner).toHaveTextContent(
        "You've saved $600,000, 6 years of your expenses. About 50% of all U.S. households hold Silver or higher.",
      );
      expect(banner).not.toHaveTextContent(/hold (Legend|Master)/);
    });

    it("fallsBelowTheLowestRankThatSlippedNotOnlyTheSoonest", () => {
      expect(
        rendered(atRiskFrom(legendWith(6, { gold: slippedGold }), "legend")),
      ).toHaveTextContent("hold Silver or higher.");
    });

    describe("amongHouseholdsAtThatRankOrLower", () => {
      const curve = (
        rank: string,
        unit: string,
        steps: [number, string][],
        group = allUs,
      ) => ({
        rank,
        unit,
        group,
        steps: steps.map(([value, share]) => ({ value, share })),
      });
      const withSavings: PeersView = {
        ...survey,
        rankShares: {
          ...survey.rankShares,
          savings: [
            curve("iron", "years", [[6, "0.25"]]),
            curve("silver", "months", [[2, "0.4"]]),
            curve("silver", "years", [
              [5, "0.03"],
              [6, "0.02053"],
              [100, "0.001"],
            ]),
            curve("gold", "months", [[6, "0.6"]]),
            curve("master", "years", [[6, "0.05"]]),
          ],
        },
      };
      const shown = (view: RanksView) =>
        render(<RarityHero view={view} peers={withSavings} />).container;
      const goldSlipped = (years: number) =>
        atRiskFrom(legendWith(years, { gold: slippedGold }), "gold");

      it("saysHowManyOfThemSavedAsMuchAsYou", () => {
        expect(shown(goldSlipped(6))).toHaveTextContent(
          "You've saved $600,000, 6 years of your expenses. About 1 in 49 U.S. households who hold Silver or lower have achieved this.",
        );
      });

      it("readsFewerThanPastTheHighestStepOrTheCap", () => {
        expect(shown(goldSlipped(9))).toHaveTextContent(
          "Fewer than 1 in 48 U.S. households who hold Silver or lower have achieved this.",
        );
        expect(shown(goldSlipped(120))).toHaveTextContent(
          "Fewer than 1 in 1,000 U.S. households who hold Silver or lower have achieved this.",
        );
      });

      it("readsTheSameForASavingsRank", () => {
        expect(
          shown(atRiskFrom(legendWith(6), "grandmaster")),
        ).toHaveTextContent(
          "About 1 in 20 U.S. households who hold Master or lower have achieved this.",
        );
        expect(
          shown(atRiskFrom(legendWith(30, { platinum: debts(2) }), "platinum")),
        ).toHaveTextContent(
          "6 months of your expenses. About 60% of all U.S. households who hold Gold or lower have achieved this.",
        );
      });

      it("saysOnlyIronWhenYouWouldFallToTheBottom", () => {
        expect(shown(atRiskFrom(legendWith(6), "bronze"))).toHaveTextContent(
          "About 1 in 4 U.S. households who hold Iron have achieved this.",
        );
      });

      // Under a year, a years rank reads in months of that measure, which isn't Gold's cash.
      it("neverReadsMonthsOfInvestmentsAsMonthsOfCash", () => {
        const banner = shown(goldSlipped(0.2));
        expect(banner).toHaveTextContent("hold Silver or higher.");
        expect(banner).not.toHaveTextContent("achieved");
      });
    });

    it("showsNoRarityWhenYouWouldFallToIron", () => {
      const banner = rendered(atRiskFrom(legendWith(30), "bronze"));
      expect(banner).toHaveTextContent("30 years of your expenses.");
      expect(banner).not.toHaveTextContent("hold");
    });

    it("saysHowManyHoldItWhenHeldOnTheAverageAndNotAtRisk", () => {
      const view = { ...legendWith(24), atRisk: undefined };
      expect(rendered(view)).toHaveTextContent(
        "24 years of your expenses. About 1 in 21 U.S. households hold Legend.",
      );
    });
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
