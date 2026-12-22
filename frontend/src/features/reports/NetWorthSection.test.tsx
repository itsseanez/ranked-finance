import { render, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { MemoryRouter } from "react-router";
import { beforeAll, describe, expect, it, vi } from "vitest";
import type { Report } from "@/features/reports/api";
import { NetWorthSection } from "@/features/reports/NetWorthSection";
import { DEFAULT_RANGE } from "@/features/reports/url-state";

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

function renderSection() {
  render(
    <MemoryRouter>
      <NetWorthSection
        report={report}
        params={{
          range: DEFAULT_RANGE,
          accountIds: [],
          categoryKeys: [],
          merchantKeys: [],
        }}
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

    const table = screen.getByRole("table");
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
