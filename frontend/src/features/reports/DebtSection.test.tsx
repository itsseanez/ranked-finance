import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { render, screen } from "@testing-library/react";
import { describe, expect, it } from "vitest";
import { DebtSection } from "@/features/reports/DebtSection";
import { fullPeers, withoutCuts } from "@/features/reports/peers-fixture";
import type { PeersView, PeerStandingView } from "@/lib/peers";
import { peersQueryKey } from "@/lib/query-keys";

const couples = {
  ageBand: "35_44",
  householdType: "couple",
  unit: "household",
};

function renderDebt(view: PeersView) {
  renderDebtWith(view);
}

function renderDebtWith(view: PeersView) {
  const client = new QueryClient({
    defaultOptions: { queries: { retry: false, staleTime: Infinity } },
  });
  client.setQueryData(peersQueryKey, view);
  return render(
    <QueryClientProvider client={client}>
      <DebtSection />
    </QueryClientProvider>,
  );
}

const debts = (totalStanding?: PeerStandingView): PeersView => ({
  usOnly: false,
  debts: {
    group: couples,
    rows: [{ item: "card", mine: "0.00", holderShare: "0.45" }],
    total: "0.00",
    totalStanding,
  },
});

describe("DebtSection", () => {
  it("zeroBalanceSaysWhoCarriesIt", () => {
    renderDebt(debts({ kind: "none", percent: 30, median: "40000.00" }));
    // The row's $0 already says you carry none, so the words say only who does, like other rows.
    expect(
      screen.getAllByText("45% of couples 35–44 carry this").length,
    ).toBeGreaterThan(0);
    expect(screen.queryByText(/You don't carry one/)).toBeNull();
  });

  // No counted shared account: the server sends no standing, and the zeros mean "no data", so the
  // rows describe only the group.
  it("noStandingMakesNoClaim", () => {
    renderDebt(debts(undefined));
    expect(screen.queryByText(/You don't carry one/)).toBeNull();
    expect(screen.queryByText(/No debt/)).toBeNull();
    expect(
      screen.getAllByText("45% of couples 35–44 carry this").length,
    ).toBeGreaterThan(0);
  });

  it("debtRowsAreStrips", () => {
    renderDebt(fullPeers());
    const card = screen
      .getAllByRole("listitem")
      .find((li) => li.textContent?.includes("Credit card"));
    expect(card).toHaveTextContent(
      "You're at $0. The median among those who have one is $3,000.",
    );
    expect(card).toHaveTextContent("45% of couples 35–44");
    expect(document.body).toHaveTextContent(
      "You're at $12,000. The median is $40,000, the 10th percentile is $0 and the 90th is $180,000.",
    );
    expect(document.body).toHaveTextContent(
      "You're at 15%. The median is 40%, the 10th percentile is 0% and the 90th is 300%.",
    );
  });

  it("paymentsHaveNoMeter", () => {
    const { container } = renderDebtWith(fullPeers());
    // The old meter put its 40% line two-thirds along a 0–60% scale.
    expect(container.querySelector('[style*="66.66"]')).toBeNull();
    expect(document.body).toHaveTextContent(
      "You're at 18%. The median is 12%, the 10th percentile is 0% and the 90th is 35%.",
    );
    expect(document.body).toHaveTextContent(/9% of couples 35–44/);
  });

  it("paymentsTileHasNo40Mark", () => {
    const view = fullPeers();
    view.debts = {
      ...view.debts,
      ratios: {
        ...view.debts?.ratios,
        // As a line (no cut points) the mark used to sit, labelled, at 70.
        paymentToIncome: {
          ...view.debts?.ratios?.paymentToIncome,
          cuts: undefined,
        },
        over40Position: 70,
      },
    };
    renderDebtWith(view);
    expect(document.body).not.toHaveTextContent("Stretched");
    // The sentence still says it.
    expect(document.body).toHaveTextContent(/40% of their income/);
  });
});

describe("DebtSection curves", () => {
  const words =
    "You're at $12,000. The median is $40,000, the 10th percentile is $0 and the 90th is $180,000.";

  it("curveRowsDrawTheCurve", () => {
    const { container } = renderDebtWith(fullPeers());
    expect(container.querySelector("[data-peer-curve]")).not.toBeNull();
    expect(container).toHaveTextContent(words);
  });

  it("noCutsDrawNoCurve", () => {
    const { container } = renderDebtWith(withoutCuts(fullPeers()));
    expect(container.querySelector("[data-peer-curve]")).toBeNull();
    expect(container).toHaveTextContent(words);
  });
});
