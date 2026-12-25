import { render, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { MemoryRouter } from "react-router";
import { afterEach, describe, expect, it, vi } from "vitest";
import type { RankLine } from "@/features/reports/api";
import { CompareSection } from "@/features/reports/CompareSection";
import type { SectionKey } from "@/features/reports/layout";
import {
  couples,
  everyone,
  fullPeers as peers,
  withoutCuts,
} from "@/features/reports/peers-fixture";
import { text } from "@/features/reports/text";
import type { PeersView } from "@/lib/peers";
import { peersText } from "@/lib/peers-text";
import { peersQueryKey, ranksQueryKey } from "@/lib/query-keys";
import type { RanksView } from "@/lib/ranks";

const ranks: RanksView = {
  rank: "gold",
  ladder: [{ key: "gold", name: "Gold" }],
};

afterEach(() => vi.unstubAllGlobals());

function renderScorecard(
  view: PeersView | null,
  {
    rankLine,
    onGoTo,
  }: { rankLine?: RankLine; onGoTo?: (s: SectionKey) => void } = {},
) {
  const client = new QueryClient({
    defaultOptions: { queries: { retry: false, staleTime: Infinity } },
  });
  // With no view, the peers request fails.
  if (view) client.setQueryData(peersQueryKey, view);
  else
    vi.stubGlobal("fetch", async () =>
      Response.json({ status: 500 }, { status: 500 }),
    );
  client.setQueryData(ranksQueryKey, ranks);
  render(
    <QueryClientProvider client={client}>
      <MemoryRouter>
        <CompareSection rankLine={rankLine} onGoTo={onGoTo} />
      </MemoryRouter>
    </QueryClientProvider>,
  );
  return screen.getByRole("region", { name: "How you compare" });
}

/** The rows' names, in order: each row is a disclosure button. */
const rowNames = (card: HTMLElement) =>
  within(card)
    .queryAllByRole("button", { expanded: false })
    .map((b) => b.getAttribute("aria-label") ?? b.textContent ?? "");

const rowLabels = (card: HTMLElement) =>
  rowNames(card).map((name) => name.split(",")[0]);

describe("CompareSection", () => {
  it("rowsOnlyForPresentData", () => {
    // Nobody has entered income before tax, so the server sends no ratios: no ratio rows, and no
    // placeholder asking for it.
    const view = peers();
    view.debts = { ...view.debts, ratios: undefined };
    const card = renderScorecard(view);

    expect(rowLabels(card)).toEqual([
      "Net worth",
      "Cash",
      "Income after tax",
      "Compared spending",
      "Saved last year",
      "Total debt",
    ]);
    expect(card).not.toHaveTextContent(/debt-to-income/i);
    expect(card).not.toHaveTextContent(/income before tax/i);
  });

  it("rowNamesReadTheVerdict", () => {
    const card = renderScorecard(peers());

    expect(
      within(card).getByRole("button", {
        name: /^Net worth, 68th percentile\. You're at \$292,605\. The median is \$135,000, the 10th percentile is \$4,800 and the 90th is \$1,200,000\.$/,
      }),
    ).toBeInTheDocument();
    expect(
      within(card).getByRole("button", {
        name: /^Total debt, Less than 61% of the group\. You're at \$12,000\. The median is \$40,000, the 10th percentile is \$0 and the 90th is \$180,000\.$/,
      }),
    ).toBeInTheDocument();
  });

  it("groupsAreLabelledPanels", () => {
    const card = renderScorecard(peers());

    const panels = ["Wealth", "Income & spending", "Debt"].map((name) =>
      within(card).getByRole("region", { name }),
    );
    expect(panels).toHaveLength(3);
    // In document order.
    expect(
      panels[0].compareDocumentPosition(panels[1]) &
        Node.DOCUMENT_POSITION_FOLLOWING,
    ).toBeTruthy();
    expect(
      panels[1].compareDocumentPosition(panels[2]) &
        Node.DOCUMENT_POSITION_FOLLOWING,
    ).toBeTruthy();
  });

  it("canadaShowsTheHeroAndOneLine", () => {
    const card = renderScorecard(
      {
        usOnly: true,
        debts: { rows: [{ item: "card", mine: "500.00" }], total: "500.00" },
        assets: {
          rows: [{ item: "cash", mine: "1000.00", ownersOnly: false }],
        },
      },
      { rankLine: { held: "gold", changes: [] } },
    );

    expect(card).toHaveTextContent("You hold Gold");
    expect(card).toHaveTextContent(peersText.usOnly);
    expect(
      within(card).queryByRole("region", { name: "Wealth" }),
    ).not.toBeInTheDocument();
  });

  it("heroShowsWhilePeersFail", async () => {
    const card = renderScorecard(null, {
      rankLine: { held: "gold", changes: [] },
    });

    expect(card).toHaveTextContent("You hold Gold");
    expect(
      await within(card).findByText(text.compare.loadFailed),
    ).toBeInTheDocument();
  });

  it("rowOpensByKeyboardAndLinksToItsTab", async () => {
    const went: SectionKey[] = [];
    const card = renderScorecard(peers(), { onGoTo: (s) => went.push(s) });
    const row = within(card).getByRole("button", {
      name: /^Net worth, 68th percentile\. You're at \$292,605\. The median is \$135,000, the 10th percentile is \$4,800 and the 90th is \$1,200,000\.$/,
    });

    row.focus();
    await userEvent.keyboard("{Enter}");

    expect(row).toHaveAttribute("aria-expanded", "true");
    expect(row).toHaveFocus();
    expect(card).toHaveTextContent("Higher than about 68% of couples 35–44");

    await userEvent.tab();
    const link = within(card).getByRole("link", { name: "See Net worth →" });
    expect(link).toHaveFocus();

    await userEvent.keyboard("{Enter}");
    expect(went).toEqual(["net_worth"]);
  });

  it("sourcesShowWithoutAClick", () => {
    const card = renderScorecard(peers());

    // Visible, not behind a closed toggle (spec, Anti-goals).
    const sources = within(card).getByText(
      /Survey of Consumer Finances.*Consumer Expenditure Survey/,
    );
    expect(sources).toBeVisible();
  });

  it("allHouseholdsNamedWithoutAboutYou", async () => {
    const card = renderScorecard(peers({}, everyone));

    expect(card).toHaveTextContent("All U.S. households");
    await userEvent.click(
      within(card).getByRole("button", { name: /^Net worth,/ }),
    );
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

    expect(rowNames(card)).toHaveLength(0);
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
      "Net worth",
      "Cash",
      "Total debt",
      "Debt-to-income",
    ]);
    expect(card).toHaveTextContent(/3 complete months/);
  });
});

/** A literal for a RegExp: the figures carry "$" and ".". */
const escape = (text: string) => text.replace(/[.*+?^${}()|[\]\\]/g, "\\$&");

describe("CompareSection curves", () => {
  it("curveRowsDrawTheCurve", () => {
    const words =
      "You're at $292,605. The median is $135,000, the 10th percentile is $4,800 and the 90th is $1,200,000.";
    const curved = renderScorecard(peers());
    expect(curved.querySelector("[data-peer-curve]")).not.toBeNull();
    // The figures are the row's name for screen readers (the open row doesn't repeat them).
    expect(
      within(curved).getByRole("button", { name: new RegExp(escape(words)) }),
    ).toBeInTheDocument();
  });

  it("noCutsDrawNoCurve", () => {
    const words =
      "You're at $292,605. The median is $135,000, the 10th percentile is $4,800 and the 90th is $1,200,000.";
    const line = renderScorecard(withoutCuts(peers()));
    expect(line.querySelector("[data-peer-curve]")).toBeNull();
    expect(
      within(line).getByRole("button", { name: new RegExp(escape(words)) }),
    ).toBeInTheDocument();
  });
});
