import { render, screen, within } from "@testing-library/react";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { MemoryRouter } from "react-router";
import { describe, expect, it } from "vitest";
import { CompareSection } from "@/features/reports/CompareSection";
import {
  couples,
  everyone,
  fullPeers as peers,
} from "@/features/reports/peers-fixture";
import type { PeersView } from "@/lib/peers";
import { peersQueryKey, ranksQueryKey } from "@/lib/query-keys";
import type { RanksView } from "@/lib/ranks";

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
