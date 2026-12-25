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
      },
      ratios: {
        debtToIncomePercent: "15.0",
        debtToIncome: {
          kind: "less",
          percent: 55,
          median: "40.0",
          low: "0.0",
          high: "300.0",
        },
        paymentToIncomePercent: "18.0",
        paymentToIncome: {
          kind: "more",
          percent: 52,
          median: "12.0",
          low: "0.0",
          high: "35.0",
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
