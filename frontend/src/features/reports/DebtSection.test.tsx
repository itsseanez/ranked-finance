import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { render, screen } from "@testing-library/react";
import { describe, expect, it } from "vitest";
import { DebtSection } from "@/features/reports/DebtSection";
import type { PeersView, PeerStandingView } from "@/lib/peers";
import { peersQueryKey } from "@/lib/query-keys";

const couples = {
  ageBand: "35_44",
  householdType: "couple",
  unit: "household",
};

function renderDebt(view: PeersView) {
  const client = new QueryClient({
    defaultOptions: { queries: { retry: false, staleTime: Infinity } },
  });
  client.setQueryData(peersQueryKey, view);
  render(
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
  it("zeroBalanceSaysYouCarryNone", () => {
    renderDebt(debts({ kind: "none", percent: 30, median: "40000.00" }));
    expect(
      screen.getByText("You don't carry one; 45% of couples 35–44 do"),
    ).toBeTruthy();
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
});
