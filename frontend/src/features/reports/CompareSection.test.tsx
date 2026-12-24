import { render, screen, within } from "@testing-library/react";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { MemoryRouter } from "react-router";
import { describe, expect, it } from "vitest";
import { CompareSection } from "@/features/reports/CompareSection";
import type { PeersView } from "@/lib/peers";
import { peersQueryKey, ranksQueryKey } from "@/lib/query-keys";
import type { RanksView } from "@/lib/ranks";

const couples = {
  ageBand: "35_44",
  householdType: "couple",
  unit: "household",
};
const everyone = { ageBand: "all", householdType: "all", unit: "household" };

/** A U.S. household with 12 months of history and every comparison present. */
function peers(over: Partial<PeersView> = {}, group = couples): PeersView {
  return {
    usOnly: false,
    requested: group,
    rankShares: { group, shares: [{ rank: "gold", share: "0.21000" }] },
    netWorth: {
      group,
      percentile: 68,
      median: "135000.00",
      currency: "USD",
      source: "SIPP",
      surveyYear: 2025,
    },
    income: {
      group,
      percentile: 52,
      median: "80000.00",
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
      totalStanding: { kind: "less", percent: 61, median: "40000.00" },
      ratios: {
        debtToIncomePercent: "15.0",
        debtToIncome: { kind: "less", percent: 55, median: "40.0" },
        paymentToIncomePercent: "18.0",
        paymentToIncome: { kind: "more", percent: 52, median: "12.0" },
        over40: false,
        over40Share: "0.09",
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
          standing: { kind: "more", percent: 72, median: "8000.00" },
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

const ranks: RanksView = {
  rank: "gold",
  ladder: [{ key: "gold", name: "Gold" }],
};

function renderScorecard(view: PeersView) {
  const client = new QueryClient({
    defaultOptions: { queries: { retry: false, staleTime: Infinity } },
  });
  client.setQueryData(peersQueryKey, view);
  client.setQueryData(ranksQueryKey, ranks);
  render(
    <QueryClientProvider client={client}>
      <MemoryRouter>
        <CompareSection />
      </MemoryRouter>
    </QueryClientProvider>,
  );
  return screen.getByRole("region", { name: "How you compare" });
}

/** The scorecard's row labels, in order. */
const rowLabels = (card: HTMLElement) =>
  within(card)
    .queryAllByRole("listitem")
    .map((li) => li.querySelector("[data-row-label]")?.textContent);

describe("CompareSection", () => {
  it("rowsOnlyForPresentData", () => {
    // Nobody has entered income before tax, so the server sends no ratios: no ratio rows, and no
    // placeholder asking for it.
    const view = peers();
    view.debts = { ...view.debts, ratios: undefined };
    const card = renderScorecard(view);

    expect(rowLabels(card)).toEqual([
      "Rank",
      "Net worth",
      "Income after tax",
      "Compared spending",
      "Total debt",
      "Saved last year",
      "Cash",
    ]);
    expect(card).not.toHaveTextContent(/debt-to-income/i);
    expect(card).not.toHaveTextContent(/income before tax/i);
  });

  it("showsEveryRowInOrderWhenPresent", () => {
    const card = renderScorecard(peers());

    expect(rowLabels(card)).toEqual([
      "Rank",
      "Net worth",
      "Income after tax",
      "Compared spending",
      "Total debt",
      "Debt-to-income",
      "Debt payments",
      "Saved last year",
      "Cash",
    ]);
    // Rows read in words, and the rank row goes to the Ranks page.
    expect(card).toHaveTextContent("Less debt than about 61% of couples 35–44");
    expect(within(card).getByRole("link", { name: /^Rank\b/ })).toHaveAttribute(
      "href",
      "/ranks",
    );
    expect(
      within(card).getByRole("link", { name: /^Total debt\b.*go to Debt$/ }),
    ).toHaveAttribute("href", "#report-section-debt");
    expect(card).toHaveTextContent(/Consumer Expenditure Survey/);
  });

  it("canadaShowsOneLine", () => {
    const card = renderScorecard({
      usOnly: true,
      debts: { rows: [{ item: "card", mine: "500.00" }], total: "500.00" },
      assets: { rows: [{ item: "cash", mine: "1000.00", ownersOnly: false }] },
    });

    expect(card).toHaveTextContent(/cover the U\.S\. only for now/);
    expect(within(card).queryAllByRole("listitem")).toHaveLength(0);
  });

  it("allHouseholdsNamedWithoutAboutYou", () => {
    const card = renderScorecard(peers({}, everyone));

    expect(card).toHaveTextContent("All U.S. households");
    expect(card).toHaveTextContent(
      "Higher than about 68% of all U.S. households",
    );
    expect(card).not.toHaveTextContent(/about you/i);
  });

  it("fewMonthsLineWhenNothingElseToCompare", () => {
    // A new U.S. household: under 3 months and no balances to compare yet. The reason is too
    // little history, never "Nothing to compare yet".
    const card = renderScorecard({
      usOnly: false,
      requested: couples,
      debts: { rows: [], total: "0.00" },
      assets: { rows: [] },
      sources: [],
    });

    expect(within(card).queryAllByRole("listitem")).toHaveLength(0);
    expect(card).toHaveTextContent(/3 complete months/);
    expect(card).not.toHaveTextContent(/nothing to compare/i);
  });

  it("tooFewMonthsHidesFlowRows", () => {
    // Under 3 complete months the server sends no flows: income, spending, saved, and the payment
    // ratio are null. Balances still compare.
    const view = peers({
      income: undefined,
      spending: undefined,
      saved: undefined,
    });
    view.debts = {
      ...view.debts,
      ratios: {
        ...view.debts?.ratios,
        paymentToIncomePercent: undefined,
        paymentToIncome: undefined,
        over40: undefined,
        over40Share: undefined,
      },
    };
    const card = renderScorecard(view);

    expect(rowLabels(card)).toEqual([
      "Rank",
      "Net worth",
      "Total debt",
      "Debt-to-income",
      "Cash",
    ]);
    expect(card).toHaveTextContent(/3 complete months/);
  });
});
