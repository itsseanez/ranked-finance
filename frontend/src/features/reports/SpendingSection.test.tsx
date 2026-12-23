import { render, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import {
  MemoryRouter,
  Outlet,
  RouterProvider,
  ScrollRestoration,
  createMemoryRouter,
  useLocation,
} from "react-router";
import { beforeAll, describe, expect, it, vi } from "vitest";
import type { Report } from "@/features/reports/api";
import { SpendingSection } from "@/features/reports/SpendingSection";
import { CURRENT_MONTH } from "@/features/reports/period";

beforeAll(() => {
  // Recharts' ResponsiveContainer measures its box; jsdom has no layout.
  globalThis.ResizeObserver ??= class {
    observe() {}
    unobserve() {}
    disconnect() {}
  };
});

const report = {
  currency: "USD",
  spending: {
    groups: [
      { key: "food", amount: "300.00", previous: "250.00", categories: [] },
      { key: "home", amount: "900.00", previous: "900.00", categories: [] },
    ],
    topMerchants: [
      {
        merchant: "Grocer",
        merchantKey: "GROCER",
        spending: "120.00",
        count: 4,
      },
    ],
    pace: {
      period: "month",
      granularity: "day",
      points: [
        {
          position: 1,
          date: "2026-12-01",
          previousDate: "2026-11-01",
          current: "900.00",
          previous: "1000.00",
        },
        {
          position: 2,
          date: "2026-12-02",
          previousDate: "2026-11-02",
          current: "1200.00",
          previous: "1380.00",
        },
        {
          position: 3,
          date: "2026-12-03",
          previousDate: "2026-11-03",
          previous: "1400.00",
        },
        { position: 4, date: "2026-12-04" },
      ],
      through: "2026-12-02",
      currentToDate: "1200.00",
      previousAtSamePoint: "1380.00",
      difference: "-180.00",
      previousFrom: "2026-11-01",
      previousTo: "2026-11-30",
      previousDays: 30,
    },
  },
} as Report;

function Where() {
  return <output data-testid="search">{useLocation().search}</output>;
}
const search = () => screen.getByTestId("search").textContent;

function renderSection(onDrill = vi.fn()) {
  const names: Record<string, string> = { food: "Food", home: "Home" };
  render(
    <MemoryRouter>
      <Where />
      <SpendingSection
        report={report}
        params={{
          period: CURRENT_MONTH,
          scope: "household",
          accountIds: [],
          categoryKeys: [],
          merchantKeys: [],
        }}
        nameOf={(key) => names[key ?? ""] ?? key ?? ""}
        onDrill={onDrill}
      />
    </MemoryRouter>,
  );
  return onDrill;
}

describe("SpendingSection views", () => {
  it("starts on Bars: groups largest first with their share, and no table", () => {
    renderSection();
    const bars = screen.getByRole("list", {
      name: "Spending by category group, largest first",
    });
    const rows = within(bars).getAllByRole("listitem");
    expect(rows[0]).toHaveTextContent("Home$90075%");
    expect(rows[1]).toHaveTextContent("Food$30025%");
    // The only tables are the print copy that follows the chart.
    expect(screen.getAllByRole("table").length).toBeGreaterThan(0);
    for (const table of screen.getAllByRole("table"))
      expect(table.closest("[data-print-table]")).not.toBeNull();
  });

  it("switches to Donut and to Table, and each shows something different", async () => {
    const user = userEvent.setup();
    renderSection();

    await user.click(screen.getByRole("radio", { name: "Donut" }));
    expect(
      screen.getByRole("figure", {
        name: "Donut chart of each category group's share of spending",
      }),
    ).toBeInTheDocument();
    expect(
      screen.queryByRole("list", {
        name: "Spending by category group, largest first",
      }),
    ).not.toBeInTheDocument();
    expect(search()).toBe("?spendingView=donut");

    await user.click(screen.getByRole("radio", { name: "Table" }));
    expect(screen.getAllByRole("table").length).toBeGreaterThan(0);
    expect(document.querySelector("[data-print-table]")).toBeNull();
    expect(
      screen.queryByRole("figure", { name: /Donut chart/ }),
    ).not.toBeInTheDocument();
    expect(search()).toBe("?spendingView=table");
  });

  it("shows the running total against last month, with its numbers in a table", async () => {
    const user = userEvent.setup();
    renderSection();
    expect(
      screen.getByRole("figure", {
        name: /running total through this period, with the previous period as a dashed line/,
      }),
    ).toBeInTheDocument();
    expect(
      screen.getAllByText(
        "$1,200 by Dec 2, $180 less than November by then",
      )[0],
    ).toBeInTheDocument();
    expect(screen.getAllByText("November")[0]).toBeInTheDocument();

    await user.click(screen.getByRole("radio", { name: "Table" }));
    const table = screen.getByRole("table", {
      name: "Running total of spending, this period and the previous one",
    });
    const rows = within(table).getAllByRole("row");
    expect(rows[0]).toHaveTextContent(
      "DateDecemberDate in the previous periodNovember",
    );
    expect(rows[2]).toHaveTextContent("Dec 2$1,200Nov 2$1,380");
    // After today only last month has a total.
    expect(rows[3]).toHaveTextContent("Dec 3—Nov 3$1,400");
    // A day neither line reaches yet stays on the chart's axis but not in the table.
    expect(rows).toHaveLength(4);
  });

  it("drills into a group from its bar's name", async () => {
    const user = userEvent.setup();
    const onDrill = renderSection();
    await user.click(
      screen.getAllByRole("button", {
        name: "Show the transactions for Food",
      })[0],
    );
    expect(onDrill).toHaveBeenCalledWith(
      expect.objectContaining({
        total: "$300",
        target: { groupKey: "food", flow: "spending", month: undefined },
      }),
    );
  });
});

describe("SpendingSection scroll", () => {
  it("keeps the page where it is when the view changes", async () => {
    const user = userEvent.setup();
    const scrollTo = vi.fn();
    window.scrollTo = scrollTo as typeof window.scrollTo;
    const router = createMemoryRouter(
      [
        {
          // The app shell's ScrollRestoration scrolls to the top on a navigation.
          element: (
            <>
              <ScrollRestoration />
              <Outlet />
            </>
          ),
          children: [
            {
              path: "/reports",
              element: (
                <SpendingSection
                  report={report}
                  params={{
                    period: CURRENT_MONTH,
                    scope: "household",
                    accountIds: [],
                    categoryKeys: [],
                    merchantKeys: [],
                  }}
                  nameOf={(key) => key ?? ""}
                  onDrill={vi.fn()}
                />
              ),
            },
          ],
        },
      ],
      { initialEntries: ["/reports"] },
    );
    render(<RouterProvider router={router} />);
    scrollTo.mockClear();

    await user.click(screen.getByRole("radio", { name: "Donut" }));

    expect(router.state.location.search).toBe("?spendingView=donut");
    expect(scrollTo).not.toHaveBeenCalledWith(0, 0);
  });
});
