import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { render, screen } from "@testing-library/react";
import { fullPeers } from "@/features/reports/peers-fixture";
import { formatMoney } from "@/lib/money";
import type { ReactNode } from "react";
import { describe, expect, it } from "vitest";
import { IncomePeers } from "@/features/reports/IncomePeers";
import { NetWorthPeers } from "@/features/reports/NetWorthPeers";
import { CURRENT_MONTH } from "@/features/reports/period";
import { SpendingPeers } from "@/features/reports/SpendingPeers";
import type { ReportParams } from "@/features/reports/url-state";
import type { PeersView } from "@/lib/peers";
import { peersQueryKey } from "@/lib/query-keys";
import { wholeText } from "@/test/whole-text";

const couples = {
  ageBand: "35_44",
  householdType: "couple",
  unit: "household",
};

const params: ReportParams = {
  period: CURRENT_MONTH,
  scope: "household",
  accountIds: [],
  categoryKeys: [],
  merchantKeys: [],
};
const context = { alone: false, hasPrivateAccounts: false };

function renderWith(view: PeersView, part: ReactNode) {
  const client = new QueryClient({
    defaultOptions: { queries: { retry: false, staleTime: Infinity } },
  });
  client.setQueryData(peersQueryKey, view);
  render(<QueryClientProvider client={client}>{part}</QueryClientProvider>);
}

const saved = (spentLess: boolean): PeersView => ({
  usOnly: false,
  saved: { group: couples, spentLess, share: "0.58000", monthsUsed: 12 },
});

describe("IncomePeers", () => {
  // The SCF has a third answer ("about the same"), so the other share is never 100 − share.
  it("savedSentencesNameTheShareThatSpentLess", () => {
    renderWith(
      saved(true),
      <IncomePeers params={params} context={context} currency="USD" />,
    );
    expect(
      screen.getByText(
        wholeText(
          "You spent less than you brought in. So did 58% of couples 35–44.",
        ),
      ),
    ).toBeTruthy();
  });

  it("spentMoreKeepsTheSameShare", () => {
    renderWith(
      saved(false),
      <IncomePeers params={params} context={context} currency="USD" />,
    );
    expect(
      screen.getByText(
        wholeText(
          "You spent more than you brought in. 58% of couples 35–44 spent less than they brought in.",
        ),
      ),
    ).toBeTruthy();
    expect(screen.queryByText(/42%/)).toBeNull();
  });

  it("missingPercentileMakesNoIncomeClaim", () => {
    renderWith(
      {
        ...saved(true),
        income: { group: couples, median: "80000.00", source: "CPS" },
      },
      <IncomePeers params={params} context={context} currency="USD" />,
    );
    expect(screen.queryByText(/Income after tax/)).toBeNull();
    expect(screen.queryByText(/than about/)).toBeNull();
    expect(screen.getByText(/You spent less/)).toBeTruthy();
  });
});

describe("IncomePeers strip", () => {
  it("incomeStripReadsItsNumbers", () => {
    renderWith(
      fullPeers(),
      <IncomePeers params={params} context={context} currency="USD" />,
    );
    expect(document.body).toHaveTextContent(
      "You're at $84,000. The median is $80,000, the 10th percentile is $22,000 and the 90th is $190,000.",
    );
  });
});

describe("NetWorthPeers", () => {
  it("netWorthStripReadsItsNumbers", () => {
    renderWith(
      fullPeers(),
      <NetWorthPeers params={params} context={context} currency="USD" />,
    );
    expect(document.body).toHaveTextContent(
      "You're at $292,605. The median is $135,000, the 10th percentile is $4,800 and the 90th is $1,200,000.",
    );
  });

  it("missingPercentileMakesNoClaim", () => {
    renderWith(
      {
        usOnly: false,
        netWorth: { group: couples, median: "135000.00", source: "SIPP" },
      },
      <NetWorthPeers params={params} context={context} currency="USD" />,
    );
    expect(screen.queryByText(/than about/)).toBeNull();
  });
});

describe("SpendingPeers", () => {
  it("eachGroupIsAStrip", () => {
    renderWith(
      fullPeers(),
      <SpendingPeers
        params={params}
        context={context}
        currency="USD"
        nameOf={(k) => k ?? ""}
      />,
    );
    const groceries = screen.getByRole("listitem");
    expect(groceries).toHaveTextContent(
      `You're at ${formatMoney("900", "USD")}. The average is ${formatMoney("800", "USD")}.`,
    );
  });

  // The difference is the gap between the two whole-dollar amounts shown, not the cents' gap.
  it("differenceMatchesTheShownAmounts", () => {
    renderWith(
      {
        usOnly: false,
        sources: [{ source: "CE", surveyYear: 2025 }],
        spending: {
          group: couples,
          monthsUsed: 12,
          rows: [{ item: "groceries", mine: "900.40", average: "780.60" }],
          source: "CE",
          surveyYear: 2025,
        },
      },
      <SpendingPeers
        params={params}
        context={context}
        currency="USD"
        nameOf={(k) => k ?? ""}
      />,
    );
    expect(screen.getAllByText("$900/mo").length).toBeGreaterThan(0);
    expect(screen.getAllByText("$781/mo").length).toBeGreaterThan(0);
    expect(screen.getAllByText("$119 more").length).toBeGreaterThan(0);
    expect(screen.queryByText("$120 more")).toBeNull();
  });
});
