import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { render, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { createMemoryRouter, RouterProvider } from "react-router";
import { afterEach, describe, expect, it, vi } from "vitest";
import { ReportsPage } from "@/features/reports/ReportsPage";

// jsdom has no layout, so the charts' ResponsiveContainer needs a stand-in ResizeObserver.
class NoResize {
  observe() {}
  unobserve() {}
  disconnect() {}
}

const report = {
  range: "month:2026-11",
  from: "2026-11-01",
  to: "2026-11-30",
  today: "2026-12-22",
  currency: "USD",
  cashFlow: {
    sources: [{ key: "income.paycheck", amount: "3000.00" }],
    uses: [
      { key: "food", amount: "500.00" },
      { key: "kept_in_cash", amount: "2500.00" },
    ],
    income: "3000.00",
    spending: "500.00",
    invested: "0.00",
    saved: "2500.00",
    keptInCash: "2500.00",
    fromSavings: "0.00",
    savingsRate: 83,
    noIncome: false,
  },
  spending: {
    groups: [
      {
        key: "food",
        amount: "500.00",
        previous: "400.00",
        monthlyAverage: "450.00",
        categories: [],
      },
    ],
    months: [
      { month: "2026-11", byGroup: { food: "500.00" }, total: "500.00" },
    ],
    total: "500.00",
    previousTotal: "400.00",
    monthlyAverage: "450.00",
    averageMonths: 12,
    topMerchants: [
      {
        merchantKey: "starbucks",
        merchant: "Starbucks",
        spending: "40.00",
        count: 8,
      },
    ],
  },
  incomeSpending: {
    months: [
      {
        month: "2026-11",
        income: "3000.00",
        spending: "500.00",
        saved: "2500.00",
        savingsRate: 83,
      },
    ],
    noIncome: false,
  },
  netWorth: {
    points: [
      { date: "2026-11-30", byGroup: { cash: "5000.00" }, total: "5000.00" },
    ],
    change: { cash: "100.00" },
  },
};

function renderAt(path: string) {
  const fetch = vi.fn(async (url: string) =>
    url.startsWith("/api/v1/reports?")
      ? Response.json(report)
      : url === "/api/v1/accounts"
        ? Response.json([
            { id: "a1", name: "Checking" },
            { id: "a2", name: "Savings" },
          ])
        : url === "/api/v1/categories"
          ? Response.json([{ key: "food", name: "Food", categories: [] }])
          : Response.json([]),
  );
  vi.stubGlobal("fetch", fetch);
  vi.stubGlobal("ResizeObserver", NoResize);
  const router = createMemoryRouter(
    [{ path: "/reports", element: <ReportsPage /> }],
    { initialEntries: [path] },
  );
  render(
    <QueryClientProvider client={new QueryClient()}>
      <RouterProvider router={router} />
    </QueryClientProvider>,
  );
  return { router, fetch };
}

afterEach(() => {
  vi.unstubAllGlobals();
});

describe("ReportsPage print", () => {
  it("printCallsTheBrowsersPrint", async () => {
    const print = vi.fn();
    renderAt("/reports?period=month&at=2026-11");
    vi.stubGlobal("print", print);
    await screen.findByRole("heading", { name: "Cash flow" });

    await userEvent.click(screen.getByRole("button", { name: "Print" }));

    expect(print).toHaveBeenCalledOnce();
  });

  it("thePrintTitleNamesThePeriodAndFilters", async () => {
    renderAt(
      "/reports?period=month&at=2026-11&accountId=a1&accountId=a2&merchantKey=starbucks",
    );

    const title = await screen.findByTestId("print-title");

    expect(title).toHaveTextContent("Ranked Finance report");
    expect(title).toHaveTextContent("November 2026");
    await vi.waitFor(() =>
      expect(title).toHaveTextContent(
        "Accounts: Checking, Savings · Merchant: Starbucks",
      ),
    );
  });

  it("everySectionKeepsItsTableForPrint", async () => {
    renderAt("/reports?period=month&at=2026-11");
    await screen.findByRole("heading", { name: "Cash flow" });

    const sections = document.querySelectorAll("section[data-section]");
    expect(sections).toHaveLength(4);
    for (const section of sections) {
      // On screen each shows its chart; the table is there for print.
      expect(
        within(section as HTMLElement).getAllByRole("table", { hidden: true })
          .length,
        section.getAttribute("data-section") ?? "",
      ).toBeGreaterThan(0);
    }
  });
});
