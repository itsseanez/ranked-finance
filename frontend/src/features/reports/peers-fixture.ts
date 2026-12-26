import type { PeersView } from "@/lib/peers";

export const couples = {
  ageBand: "35_44",
  householdType: "couple",
  unit: "household",
};
export const everyone = {
  ageBand: "all",
  householdType: "all",
  unit: "household",
};

/** 99 cut points (p1 first) straight between the given [percentile, value] anchors. */
export function cutsThrough(anchors: [number, number][]): string[] {
  return Array.from({ length: 99 }, (_, i) => {
    const p = i + 1;
    const k = anchors.findIndex(([q]) => q >= p);
    const [p1, v1] = anchors[Math.max(k - 1, 0)];
    const [p2, v2] = anchors[k];
    return (p2 === p1 ? v2 : v1 + ((v2 - v1) * (p - p1)) / (p2 - p1)).toFixed(
      2,
    );
  });
}

/** A U.S. household with 12 months of history and every comparison present. */
export function fullPeers(
  over: Partial<PeersView> = {},
  group = couples,
): PeersView {
  return {
    usOnly: false,
    requested: group,
    rankShares: { group, shares: [{ rank: "gold", share: "0.21000" }] },
    netWorth: {
      group,
      percentile: 68,
      median: "135000.00",
      low: "4800.00",
      high: "1200000.00",
      mine: "292605.00",
      cuts: cutsThrough([
        [1, -20000],
        [10, 4800],
        [50, 135000],
        [90, 1200000],
        [95, 2000000],
        [99, 6000000],
      ]),
      currency: "USD",
      source: "SIPP",
      surveyYear: 2025,
    },
    income: {
      group,
      percentile: 52,
      median: "80000.00",
      low: "22000.00",
      high: "190000.00",
      mine: "84000.00",
      cuts: cutsThrough([
        [1, 3000],
        [10, 22000],
        [50, 80000],
        [90, 190000],
        [95, 250000],
        [99, 450000],
      ]),
      currency: "USD",
      source: "CPS",
      surveyYear: 2026,
      monthsUsed: 12,
    },
    spending: {
      group,
      monthsUsed: 12,
      rows: [{ item: "groceries", mine: "900.00", average: "800.00" }],
      comparedMine: "3410.00",
      comparedAverage: "3900.00",
      notComparedMine: "1840.00",
      notComparedCategories: ["mortgage"],
      source: "CE",
      surveyYear: 2025,
    },
    debts: {
      group,
      rows: [
        {
          item: "card",
          mine: "0.00",
          holderShare: "0.45",
          holderMedian: "3000.00",
        },
      ],
      total: "12000.00",
      totalStanding: {
        kind: "less",
        percent: 61,
        median: "40000.00",
        low: "0.00",
        high: "180000.00",
        cuts: cutsThrough([
          [1, 0],
          [10, 0],
          [50, 40000],
          [90, 180000],
          [95, 260000],
          [99, 500000],
        ]),
      },
      ratios: {
        debtToIncomePercent: "15.0",
        debtToIncome: {
          kind: "less",
          percent: 55,
          median: "40.0",
          low: "0.0",
          high: "300.0",
          cuts: cutsThrough([
            [1, 0],
            [10, 0],
            [50, 40],
            [90, 300],
            [95, 420],
            [99, 800],
          ]),
        },
        paymentToIncomePercent: "18.0",
        paymentToIncome: {
          kind: "more",
          percent: 52,
          median: "12.0",
          low: "0.0",
          high: "35.0",
          cuts: cutsThrough([
            [1, 0],
            [10, 0],
            [50, 12],
            [90, 35],
            [95, 50],
            [99, 90],
          ]),
        },
        over40: false,
        over40Share: "0.09",
        over40Position: 93,
        includedNames: ["Alex"],
        missingNames: [],
      },
    },
    assets: {
      group,
      rows: [
        {
          item: "cash",
          mine: "20000.00",
          standing: {
            kind: "more",
            percent: 72,
            median: "8000.00",
            low: "0.00",
            high: "95000.00",
            cuts: cutsThrough([
              [1, 0],
              [10, 0],
              [50, 8000],
              [90, 95000],
              [95, 150000],
              [99, 400000],
            ]),
          },
          ownersOnly: false,
        },
      ],
      ownsHome: true,
      homeOwnershipShare: "0.62",
      notComparedKinds: [],
    },
    saved: { group, spentLess: true, share: "0.58", monthsUsed: 12 },
    sources: [
      { source: "SCF", surveyYear: 2025, dollarMonth: "2026-11-01" },
      { source: "SIPP", surveyYear: 2025, dollarMonth: "2026-11-01" },
      { source: "CPS", surveyYear: 2026, dollarMonth: "2026-11-01" },
      { source: "CE", surveyYear: 2025, dollarMonth: "2026-11-01" },
    ],
    ...over,
  };
}

/** The view with every group's cut points removed, as an older server or a group with none. */
export function withoutCuts<T>(view: T): T {
  return JSON.parse(
    JSON.stringify(view, (key, value) => (key === "cuts" ? undefined : value)),
  ) as T;
}
