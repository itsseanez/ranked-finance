import { render, screen, within } from "@testing-library/react";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import userEvent from "@testing-library/user-event";
import { MemoryRouter } from "react-router";
import { beforeAll, describe, expect, it, vi } from "vitest";
import type { Report } from "@/features/reports/api";
import { NetWorthSection } from "@/features/reports/NetWorthSection";
import { CURRENT_MONTH } from "@/features/reports/period";
import type { ReportScope } from "@/features/reports/url-state";
import type { PeersView } from "@/lib/peers";
import { peersQueryKey } from "@/lib/query-keys";
import { wholeText } from "@/test/whole-text";

beforeAll(() => {
  // Recharts' ResponsiveContainer measures its box; jsdom has no layout.
  globalThis.ResizeObserver ??= class {
    observe() {}
    unobserve() {}
    disconnect() {}
  };
});

// Debts are negative. Property is absent, so it gets no column.
const report = {
  currency: "USD",
  netWorth: {
    points: [
      {
        date: "2026-10-31",
        byGroup: {
          cash: "1000.00",
          investments: "5000.00",
          credit_cards: "-500.00",
          loans: "-20000.00",
        },
        total: "-14500.00",
      },
      {
        date: "2026-11-30",
        byGroup: {
          cash: "1200.00",
          investments: "5100.00",
          credit_cards: "-700.00",
          loans: "-19000.00",
        },
        total: "-13400.00",
      },
    ],
    change: {
      cash: "200.00",
      investments: "100.00",
      credit_cards: "-200.00",
      loans: "1000.00",
    },
  },
} as Report;

function renderSection(view?: string) {
  render(
    <MemoryRouter>
      <NetWorthSection
        report={report}
        params={{
          period: CURRENT_MONTH,
          scope: "household",
          accountIds: [],
          categoryKeys: [],
          merchantKeys: [],
          tagIds: [],
          untagged: false,
        }}
        frame={view ? { view, onViewChange: vi.fn() } : undefined}
        nameOf={(key) => key ?? ""}
        onDrill={vi.fn()}
      />
    </MemoryRouter>,
  );
}

describe("NetWorthSection groups", () => {
  it("splits debts into credit cards and loans, each read as debt paid down or new debt", () => {
    renderSection();

    expect(
      screen.getByText("Credit cards", { selector: "dt" }).nextSibling,
    ).toHaveTextContent("New debt $200");
    expect(
      screen.getByText("Loans", { selector: "dt" }).nextSibling,
    ).toHaveTextContent("Debt paid down $1,000");
    expect(screen.queryByText("Liabilities")).not.toBeInTheDocument();
  });

  it("gives the table a column per group present, in the accounts panel's order", async () => {
    renderSection();
    await userEvent.click(screen.getByRole("radio", { name: "Table" }));

    // The first table is the one on screen; the second is the shorter one printed in its place
    // (hidden on screen by CSS, which jsdom doesn't apply).
    const table = screen.getAllByRole("table")[0];
    const head = within(table)
      .getAllByRole("columnheader")
      .map((h) => h.textContent);
    expect(head).toEqual([
      "Date",
      "Cash",
      "Investments",
      "Credit cards",
      "Loans",
      "Total",
    ]);
    const rows = within(table).getAllByRole("row");
    expect(rows[2]).toHaveTextContent("-$700");
    expect(rows[2]).toHaveTextContent("-$19,000");
  });
});

describe("NetWorthSection views", () => {
  it("offers Chart, By type and Table, and starts on the net worth line", () => {
    renderSection();

    expect(
      screen
        .getAllByRole("radio")
        .map((r) => (r as HTMLInputElement).labels?.[0]?.textContent),
    ).toEqual(["Chart", "By type", "Table"]);
    expect(screen.getByRole("radio", { name: "Chart" })).toBeChecked();
    // The line view's key is Net worth alone, not the stacked groups.
    const key = screen.getByRole("list");
    expect(within(key).getByText("Net worth")).toBeInTheDocument();
    expect(within(key).queryByText("Cash")).not.toBeInTheDocument();
    // Change figures stay under the chart.
    expect(screen.getByText("Cash", { selector: "dt" })).toBeInTheDocument();
  });

  it("By type lists the groups and Net worth in the legend, change figures kept", () => {
    renderSection("by_type");

    const key = screen.getByRole("list");
    for (const name of [
      "Cash",
      "Investments",
      "Credit cards",
      "Loans",
      "Net worth",
    ])
      expect(within(key).getByText(name)).toBeInTheDocument();
    expect(screen.getByText("Loans", { selector: "dt" })).toBeInTheDocument();
  });
});

const couples = {
  ageBand: "35_44",
  householdType: "couple",
  unit: "household",
};

function renderWithPeers(scope: ReportScope) {
  const client = new QueryClient({
    defaultOptions: { queries: { retry: false, staleTime: Infinity } },
  });
  client.setQueryData(peersQueryKey, {
    usOnly: false,
    requested: couples,
    netWorth: {
      group: couples,
      percentile: 68,
      median: "135000.00",
      currency: "USD",
      source: "SIPP",
      surveyYear: 2025,
    },
  } satisfies PeersView);
  render(
    <QueryClientProvider client={client}>
      <MemoryRouter>
        <NetWorthSection
          report={report}
          params={{
            period: CURRENT_MONTH,
            scope,
            accountIds: [],
            categoryKeys: [],
            merchantKeys: [],
            tagIds: [],
            untagged: false,
          }}
          nameOf={(key) => key ?? ""}
          onDrill={vi.fn()}
          peerContext={{ alone: false, hasPrivateAccounts: false }}
        />
      </MemoryRouter>
    </QueryClientProvider>,
  );
}

describe("NetWorthSection peer comparison", () => {
  it("shows the net worth percentile and the typical household in Household", () => {
    renderWithPeers("household");

    expect(
      screen.getByText(
        wholeText("Higher than about 68% of couples 35–44 (SIPP)"),
      ),
    ).toBeInTheDocument();
    // The typical household is the strip's median (no separate "Typical" line).
    expect(document.body).toHaveTextContent(/median is \$135,000/i);
    expect(screen.queryByText(/^Typical:/)).toBeNull();
  });

  it("peerPartHiddenInJustMe", () => {
    renderWithPeers("me");

    expect(
      screen.getByText(
        "Peer comparison shows for the whole household with no filters.",
      ),
    ).toBeInTheDocument();
    expect(screen.queryByText(/than about/i)).not.toBeInTheDocument();
  });
});
