import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { act, render, screen, within } from "@testing-library/react";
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

const sections = (...specs: [string, boolean?, string?][]) =>
  specs.map(
    ([key, hidden = false, view = key === "spending" ? "bars" : "chart"]) => ({
      key,
      hidden,
      view,
    }),
  );
const defaultSections = sections(
  ["cash_flow"],
  ["spending"],
  ["income_spending"],
  ["net_worth"],
);

function renderAt(
  path: string,
  { layout = defaultSections, saveStatus = 204 } = {},
) {
  const fetch = vi.fn(async (url: string, init?: RequestInit) =>
    url === "/api/v1/reports/layout"
      ? init?.method === "PUT"
        ? new Response(null, {
            status: saveStatus,
            ...(saveStatus >= 400 && {
              headers: { "Content-Type": "application/problem+json" },
            }),
          })
        : Response.json({ setup: { sections: layout }, droppedFilters: 0 })
      : url.startsWith("/api/v1/reports?")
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
  const puts = () =>
    fetch.mock.calls
      .filter(([, init]) => init?.method === "PUT")
      .map(([, init]) => JSON.parse(String(init?.body)));
  return { router, fetch, puts };
}

const order = () =>
  [...document.querySelectorAll("section[data-section]")].map((s) =>
    s.getAttribute("data-section"),
  );
const spendingRadio = (name: string) =>
  within(document.querySelector('section[data-section="spending"]')!).getByRole(
    "radio",
    { name },
  );
const menuOf = (title: string) =>
  screen.getByRole("button", { name: `More for ${title}` });

afterEach(() => {
  vi.useRealTimers();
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

describe("ReportsPage layout", () => {
  it("menuMovesASectionUpAndDown", async () => {
    renderAt("/reports");
    await screen.findByRole("heading", { name: "Cash flow" });

    await userEvent.click(menuOf("Spending"));
    await userEvent.click(screen.getByRole("menuitem", { name: "Move up" }));
    expect(order()).toEqual([
      "spending",
      "cash-flow",
      "income-spending",
      "net-worth",
    ]);

    // Spending is now first, so it can't move up; Net worth is last, so it can't move down.
    await userEvent.click(menuOf("Spending"));
    expect(screen.getByRole("menuitem", { name: "Move up" })).toHaveAttribute(
      "aria-disabled",
      "true",
    );
    await userEvent.keyboard("{Escape}");
    await userEvent.click(menuOf("Net worth"));
    expect(screen.getByRole("menuitem", { name: "Move down" })).toHaveAttribute(
      "aria-disabled",
      "true",
    );
  });

  it("keyboardDragMovesASection", async () => {
    // jsdom has no layout, so give each section a box under the one before it.
    vi.spyOn(HTMLElement.prototype, "getBoundingClientRect").mockImplementation(
      function (this: HTMLElement) {
        const at = this.closest("[data-sortable]");
        const top = at
          ? [...document.querySelectorAll("[data-sortable]")].indexOf(at) * 100
          : 0;
        return new DOMRect(0, top, 500, 90);
      },
    );
    renderAt("/reports");
    await screen.findByRole("heading", { name: "Cash flow" });

    screen.getByRole("button", { name: "Move Spending" }).focus();
    await userEvent.keyboard(" ");
    await userEvent.keyboard("{ArrowDown}");
    await userEvent.keyboard(" ");

    expect(order()).toEqual([
      "cash-flow",
      "income-spending",
      "spending",
      "net-worth",
    ]);
    expect(
      await screen.findByText("Spending dropped at position 3 of 4."),
    ).toBeInTheDocument();
  });

  it("hideAndShowASection", async () => {
    renderAt("/reports");
    await screen.findByRole("heading", { name: "Cash flow" });

    await userEvent.click(menuOf("Cash flow"));
    await userEvent.click(
      screen.getByRole("menuitem", { name: "Hide section" }),
    );
    expect(
      screen.queryByRole("heading", { name: "Cash flow" }),
    ).not.toBeInTheDocument();
    expect(screen.getByText("1 hidden: Cash flow")).toBeInTheDocument();

    await userEvent.click(screen.getByRole("button", { name: "Show" }));
    await userEvent.click(screen.getByRole("menuitem", { name: "Cash flow" }));
    expect(order()).toEqual([
      "cash-flow",
      "spending",
      "income-spending",
      "net-worth",
    ]);
    expect(screen.queryByText(/hidden:/)).not.toBeInTheDocument();
  });

  it("whenEverySectionIsHiddenTheLineAndAnEmptyStateShow", async () => {
    renderAt("/reports", {
      layout: sections(
        ["cash_flow", true],
        ["spending", true],
        ["income_spending", true],
        ["net_worth", true],
      ),
    });

    expect(
      await screen.findByText(
        "4 hidden: Cash flow, Spending, Income vs spending, Net worth",
      ),
    ).toBeInTheDocument();
    expect(screen.getByText(/Every section is hidden/)).toBeInTheDocument();
  });

  it("layoutChangesAreSavedOnce", async () => {
    const { puts } = renderAt("/reports");
    await screen.findByRole("heading", { name: "Cash flow" });
    // The clock also ticks on its own, so Testing Library's waits still finish.
    vi.useFakeTimers({ shouldAdvanceTime: true });
    const user = userEvent.setup({ delay: null });

    await user.click(menuOf("Spending"));
    await user.click(screen.getByRole("menuitem", { name: "Move up" }));
    await user.click(menuOf("Net worth"));
    await user.click(screen.getByRole("menuitem", { name: "Move up" }));
    expect(puts()).toHaveLength(0);
    await act(() => vi.advanceTimersByTimeAsync(500));
    vi.useRealTimers();

    await vi.waitFor(() => expect(puts()).toHaveLength(1));
    expect(puts()[0].setup.sections.map((s: { key: string }) => s.key)).toEqual(
      ["spending", "cash_flow", "net_worth", "income_spending"],
    );
  });

  it("aFailedLayoutSaveKeepsTheChangeAndOffersRetry", async () => {
    const { puts } = renderAt("/reports", { saveStatus: 500 });
    await screen.findByRole("heading", { name: "Cash flow" });

    await userEvent.click(menuOf("Spending"));
    await userEvent.click(screen.getByRole("menuitem", { name: "Move up" }));

    const retry = await screen.findByRole(
      "button",
      { name: "Retry" },
      { timeout: 3000 },
    );
    expect(order()[0]).toBe("spending");
    await userEvent.click(retry);
    await vi.waitFor(() => expect(puts()).toHaveLength(2));
    expect(order()[0]).toBe("spending");
  });

  it("spendingViewInTheUrlBeatsTheLayout", async () => {
    renderAt("/reports?spendingView=table", {
      layout: sections(
        ["cash_flow"],
        ["spending", false, "donut"],
        ["income_spending"],
        ["net_worth"],
      ),
    });
    await screen.findByRole("heading", { name: "Spending" });

    expect(spendingRadio("Table")).toBeChecked();
  });

  it("theLayoutsSpendingViewShowsWhenTheUrlHasNone", async () => {
    renderAt("/reports", {
      layout: sections(
        ["cash_flow"],
        ["spending", false, "donut"],
        ["income_spending"],
        ["net_worth"],
      ),
    });
    await screen.findByRole("heading", { name: "Spending" });

    expect(spendingRadio("Donut")).toBeChecked();
  });

  it("hiddenSectionsAreLeftOutOfThePage", async () => {
    renderAt("/reports", {
      layout: sections(
        ["net_worth"],
        ["spending", true],
        ["cash_flow"],
        ["income_spending"],
      ),
    });
    await screen.findByRole("heading", { name: "Cash flow" });

    // Print shows exactly what is on screen: the same sections in the same order.
    expect(order()).toEqual(["net-worth", "cash-flow", "income-spending"]);
  });
});
