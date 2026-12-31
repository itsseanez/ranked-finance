import { render, screen, within } from "@testing-library/react";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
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
import type { ReportParams } from "@/features/reports/url-state";
import type { PeersView } from "@/lib/peers";
import { peersQueryKey } from "@/lib/query-keys";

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
const card = (name: string) => screen.getByRole("region", { name });
const whereItWent = () => within(card("Where it went"));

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
          tagIds: [],
          untagged: false,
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
    // The card's only table is the print copy that follows the chart.
    expect(whereItWent().getAllByRole("table").length).toBeGreaterThan(0);
    for (const table of whereItWent().getAllByRole("table"))
      expect(table.closest("[data-print-table]")).not.toBeNull();
  });

  it("switches to Donut and to Table, and each shows something different", async () => {
    const user = userEvent.setup();
    renderSection();

    await user.click(whereItWent().getByRole("radio", { name: "Donut" }));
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

    await user.click(whereItWent().getByRole("radio", { name: "Table" }));
    expect(whereItWent().getAllByRole("table").length).toBeGreaterThan(0);
    expect(
      card("Where it went").querySelector("[data-print-table]"),
    ).toBeNull();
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

    await user.click(
      within(card("Spending pace")).getByRole("button", { name: "Show table" }),
    );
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

describe("SpendingSection cards", () => {
  it("fourLabelledCards", () => {
    renderWithPeers(household);
    for (const name of [
      "Where it went",
      "Top merchants",
      "Spending pace",
      "Compared with households like yours",
    ])
      expect(card(name)).toBeInTheDocument();
    expect(
      screen.getByRole("region", { name: "Spending" }),
    ).toBeInTheDocument();
  });

  it("merchantsSwitchShowsTheDonut", async () => {
    const user = userEvent.setup();
    renderSection();
    const merchants = within(card("Top merchants"));
    expect(
      merchants.getByRole("list", { name: "Top merchants by spending" }),
    ).toBeInTheDocument();

    await user.click(merchants.getByRole("radio", { name: "Donut" }));

    const donut = merchants.getByRole("list", {
      name: "Each top merchant's share of all spending",
    });
    expect(donut).toHaveTextContent("Grocer$12010%");
    expect(donut).toHaveTextContent("Everything else$1,08090%");
    // Where it went keeps its own view.
    expect(
      whereItWent().getByRole("list", {
        name: "Spending by category group, largest first",
      }),
    ).toBeInTheDocument();
    expect(search()).not.toContain("spendingView");
  });
});

describe("SpendingSection merchants donut", () => {
  it("allRefundMerchantsSayWhyThereIsNoDonut", async () => {
    const user = userEvent.setup();
    const refunds = {
      ...report,
      spending: {
        ...report.spending,
        topMerchants: [
          {
            merchant: "Returns",
            merchantKey: "R",
            spending: "-20.00",
            count: 1,
          },
        ],
      },
    } as Report;
    render(
      <MemoryRouter>
        <SpendingSection
          report={refunds}
          params={household}
          nameOf={(key) => key ?? ""}
          onDrill={vi.fn()}
        />
      </MemoryRouter>,
    );
    const merchants = within(card("Top merchants"));
    await user.click(merchants.getByRole("radio", { name: "Donut" }));
    expect(card("Top merchants")).toHaveTextContent(
      "One merchant had more refunds than purchases",
    );
    expect(card("Top merchants")).not.toHaveTextContent(
      "Nothing in this range",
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
                    tagIds: [],
                    untagged: false,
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

    await user.click(whereItWent().getByRole("radio", { name: "Donut" }));

    expect(router.state.location.search).toBe("?spendingView=donut");
    expect(scrollTo).not.toHaveBeenCalledWith(0, 0);
  });
});

const couples = {
  ageBand: "35_44",
  householdType: "couple",
  unit: "household",
};

const peers: PeersView = {
  usOnly: false,
  requested: couples,
  spending: {
    group: couples,
    monthsUsed: 12,
    rows: [
      { item: "groceries", mine: "900.00", average: "780.00" },
      { item: "health_care", mine: "200.00", average: "245.00" },
    ],
    comparedMine: "1100.00",
    comparedAverage: "1025.00",
    notComparedMine: "1840.00",
    notComparedCategories: [
      "mortgage",
      "car_payment",
      "general_merchandise",
      "cash_atm",
    ],
    source: "CE",
    surveyYear: 2025,
  },
  sources: [{ source: "CE", surveyYear: 2025, dollarMonth: "2026-11-01" }],
};

const household: ReportParams = {
  period: CURRENT_MONTH,
  scope: "household",
  accountIds: [],
  categoryKeys: [],
  merchantKeys: [],
  tagIds: [],
  untagged: false,
};

/** The section inside the Reports page, with the peer comparison's data in the cache. */
function renderWithPeers(params: ReportParams, view?: string) {
  const client = new QueryClient({
    defaultOptions: { queries: { retry: false, staleTime: Infinity } },
  });
  client.setQueryData(peersQueryKey, peers);
  const names: Record<string, string> = {
    mortgage: "Mortgage",
    car_payment: "Car payment",
    general_merchandise: "General merchandise",
    cash_atm: "Cash and ATM",
  };
  render(
    <QueryClientProvider client={client}>
      <MemoryRouter>
        <SpendingSection
          report={report}
          params={params}
          nameOf={(key) => names[key ?? ""] ?? key ?? ""}
          onDrill={vi.fn()}
          frame={view ? { view, onViewChange: vi.fn() } : undefined}
          peerContext={{ alone: false, hasPrivateAccounts: false }}
        />
      </MemoryRouter>
    </QueryClientProvider>,
  );
}

const peerBars = () =>
  screen.queryByRole("list", {
    name: "Your monthly spending and the average, by comparison group",
  });

describe("SpendingSection peer comparison", () => {
  it("peerPartCollapsesWithFilter", () => {
    renderWithPeers({
      ...household,
      merchantKeys: ["GROCER"],
      tagIds: [],
      untagged: false,
    });

    expect(
      screen.getByText(
        "Peer comparison shows for the whole household with no filters.",
      ),
    ).toBeInTheDocument();
    expect(peerBars()).not.toBeInTheDocument();
  });

  it("peerPartShowsInEveryView", () => {
    for (const view of ["bars", "donut", "table"]) {
      renderWithPeers(household, view);
      const rows = within(peerBars()!).getAllByRole("listitem");
      expect(rows[0]).toHaveTextContent("Groceries");
      expect(rows[1]).toHaveTextContent("Doctor, dental, and vision");
      // Each row's difference is in the table behind the bars.
      const table = screen.getByRole("table", {
        name: "Your monthly spending and the average, by comparison group",
      });
      expect(table).toHaveTextContent("$120 more");
      expect(table).toHaveTextContent("$45 less");
      // The FSA/HSA caveat sits under Health care.
      expect(rows[1]).toHaveTextContent(/FSA or HSA/);
      expect(
        screen.getByRole("table", {
          name: "Your monthly spending and the average, by comparison group",
        }),
      ).toBeInTheDocument();
      document.body.innerHTML = "";
    }
  });

  it("comparisonFollowsThePeriod", () => {
    const table = () =>
      screen.getByRole("table", { name: /spending and the average/ });

    renderWithPeers({
      ...household,
      period: { kind: "period", unit: "quarter", at: null },
    });
    // Groceries: $900 and $780 a month are $2,700 and $2,340 a quarter.
    expect(document.body).toHaveTextContent(
      "You're at $2,700. The average is $2,340.",
    );
    expect(table()).toHaveTextContent("$2,700/qtr");
    expect(table()).toHaveTextContent("$360 more");
    expect(table()).toHaveTextContent("Yours per quarter");
    expect(
      screen.getByText(/^\$5,520\/qtr isn't compared/),
    ).toBeInTheDocument();
    document.body.innerHTML = "";

    renderWithPeers({
      ...household,
      period: { kind: "period", unit: "year", at: null },
    });
    expect(document.body).toHaveTextContent(
      "You're at $10,800. The average is $9,360.",
    );
    expect(table()).toHaveTextContent("$10,800/yr");
    expect(table()).toHaveTextContent("Average per year");
    // The percent doesn't change with the period.
    expect(document.body).toHaveTextContent(/7% more than average/);
    document.body.innerHTML = "";

    // A custom range stays monthly.
    renderWithPeers({
      ...household,
      period: { kind: "custom", from: "2026-11-03", to: "2026-12-10" },
    });
    expect(table()).toHaveTextContent("$900/mo");
  });

  it("notComparedLineNamesAmount", () => {
    renderWithPeers(household);

    expect(
      screen.getByText(
        "$1,840/mo isn't compared (mortgage, car payment, general merchandise, and others) because the survey counts it differently.",
      ),
    ).toBeInTheDocument();
  });
});
