import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { act, render, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { createMemoryRouter, RouterProvider } from "react-router";
import { afterEach, describe, expect, it, vi } from "vitest";
import { ReportsPage } from "@/features/reports/ReportsPage";
import { fullPeers } from "@/features/reports/peers-fixture";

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
    unit: "month",
    buckets: [
      {
        start: "2026-11-01",
        end: "2026-11-30",
        income: "3000.00",
        spending: "500.00",
        saved: "2500.00",
        savedSoFar: "2500.00",
        savingsRate: 83,
      },
    ],
  },
  rank: { held: "silver", changes: [] },
  income: {
    total: "3100.00",
    unit: "month",
    byCategory: [
      { key: "income.paycheck", amount: "3000.00" },
      { key: "income.interest", amount: "100.00" },
    ],
    byPayer: [
      {
        merchantKey: "acme",
        merchant: "Acme Corp",
        amount: "3000.00",
        count: 2,
      },
      { amount: "100.00", count: 1 },
    ],
    buckets: [
      {
        start: "2026-11-01",
        end: "2026-11-30",
        byCategory: {
          "income.paycheck": "3000.00",
          "income.interest": "100.00",
        },
        byPayer: { acme: "3000.00", "": "100.00" },
        total: "3100.00",
      },
    ],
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
    ([
      key,
      hidden = false,
      view = key === "spending" || key === "income"
        ? "bars"
        : ["compare", "debt", "assets"].includes(key)
          ? "list"
          : "chart",
    ]) => ({
      key,
      hidden,
      view,
    }),
  );
const defaultSections = sections(
  ["compare"],
  ["cash_flow"],
  ["spending"],
  ["income"],
  ["income_spending"],
  ["net_worth"],
  ["debt"],
  ["assets"],
);

/** The chart sections with the peer sections hidden, so layout tests see only these. */
const chartSections = sections(
  ["cash_flow"],
  ["spending"],
  ["income"],
  ["income_spending"],
  ["net_worth"],
  ["compare", true],
  ["debt", true],
  ["assets", true],
);

/** "-debt" is a hidden card. */
const cards = (...keys: string[]) =>
  keys.map((key) =>
    key.startsWith("-")
      ? { key: key.slice(1), hidden: true }
      : { key, hidden: false },
  );
type CardLayout = {
  page: string;
  device: "web" | "phone";
  cards: ReturnType<typeof cards>;
};
/** Your layout of one tab, at the width tests run at (jsdom is 1024px wide). */
const yours = (tab: string, ...keys: string[]): CardLayout => ({
  page: `reports.${tab}`,
  device: "web",
  cards: cards(...keys),
});
/** Every tab's cards in the default order, as Save and Update send them. */
const defaultCards = {
  cash_flow: cards("cash_flow", "income_spending"),
  spending: cards("where_it_went", "merchants", "pace", "compared"),
  net_worth: cards("net_worth", "assets", "debt"),
  compare: cards("rank", "wealth", "income_spending", "debt"),
};

type StoredReport = {
  name: string;
  setup: Record<string, unknown>;
  droppedFilters?: number;
};

const problem = (status: number, error: string, detail: string) =>
  new Response(JSON.stringify({ status, error, detail }), {
    status,
    headers: { "Content-Type": "application/problem+json" },
  });

/** A small stand-in for the saved report endpoints, holding its reports in a map. */
function savedServer(initial: Record<string, StoredReport>) {
  const reports = new Map(Object.entries(initial));
  let next = reports.size + 1;
  const clash = (name: string, except?: string) =>
    [...reports].some(
      ([id, r]) => id !== except && r.name.toLowerCase() === name.toLowerCase(),
    );
  return (url: string, init?: RequestInit): Response | null => {
    const method = init?.method ?? "GET";
    const body = init?.body ? JSON.parse(String(init.body)) : {};
    if (url === "/api/v1/reports/saved") {
      if (method === "GET")
        return Response.json(
          [...reports].map(([id, r]) => ({ id, name: r.name })),
        );
      if (clash(body.name))
        return problem(
          409,
          "conflict",
          `This household already has a report called '${body.name}'`,
        );
      const id = `r${next++}`;
      reports.set(id, { name: body.name, setup: body.setup });
      return Response.json({ id, name: body.name }, { status: 201 });
    }
    const match = url.match(/^\/api\/v1\/reports\/saved\/(.+)$/);
    if (!match) return null;
    const id = match[1];
    const stored = reports.get(id);
    if (!stored) return problem(404, "not_found", "No such report");
    if (method === "GET")
      return Response.json({
        id,
        name: stored.name,
        setup: stored.setup,
        droppedFilters: stored.droppedFilters ?? 0,
      });
    if (method === "DELETE") {
      reports.delete(id);
      return new Response(null, { status: 204 });
    }
    if (body.name && clash(body.name, id))
      return problem(
        409,
        "conflict",
        `This household already has a report called '${body.name}'`,
      );
    reports.set(id, {
      name: body.name ?? stored.name,
      setup: body.setup ?? stored.setup,
    });
    return Response.json({ id, name: body.name ?? stored.name });
  };
}

function renderAt(
  path: string,
  {
    layout = defaultSections,
    saveStatus = 204,
    saved = {} as Record<string, StoredReport>,
    holdReport = false,
    role = "member",
    people = 2 as number | "error",
    holdHousehold = false,
    peers = null as Record<string, unknown> | null,
    incomeSpending = report.incomeSpending as Record<string, unknown>,
    foodName = "Food",
    reportError = null as Response | null,
    cardLayouts = [] as CardLayout[],
    cardsStatus = 200,
  } = {},
) {
  const savedRoutes = savedServer(saved);
  // With holdReport, the report (and so today) arrives only when `releaseReport` is called.
  let releaseReport = () => {};
  const held = new Promise<void>((resolve) => {
    releaseReport = resolve;
  });
  if (!holdReport) releaseReport();
  let releaseHousehold = () => {};
  const householdHeld = new Promise<void>((resolve) => {
    releaseHousehold = resolve;
  });
  if (!holdHousehold) releaseHousehold();
  const fetch = vi.fn(
    async (url: string, init?: RequestInit) =>
      savedRoutes(url, init) ??
      (url.startsWith("/api/v1/card-layouts")
        ? init?.method === "GET"
          ? Response.json({ layouts: cardLayouts }, { status: cardsStatus })
          : new Response(null, { status: 204 })
        : null) ??
      (url === "/api/v1/reports/layout"
        ? init?.method === "PUT"
          ? new Response(null, {
              status: saveStatus,
              ...(saveStatus >= 400 && {
                headers: { "Content-Type": "application/problem+json" },
              }),
            })
          : Response.json({ setup: { sections: layout }, droppedFilters: 0 })
        : url.startsWith("/api/v1/reports?")
          ? held.then(() =>
              reportError
                ? reportError.clone()
                : Response.json({ ...report, incomeSpending }),
            )
          : url.startsWith("/api/v1/reports/transactions/summary")
            ? Response.json({
                count: 0,
                largest: null,
                average: null,
                income: "0.00",
                spending: "0.00",
                invested: "0.00",
              })
            : url.startsWith("/api/v1/reports/transactions")
              ? Response.json({ items: [], days: [], next: null })
              : url === "/api/v1/me"
                ? Response.json({ id: "u1", role })
                : url === "/api/v1/household"
                  ? householdHeld.then(() =>
                      people === "error"
                        ? problem(500, "internal", "Something went wrong")
                        : Response.json({
                            id: "h1",
                            people: Array.from({ length: people }, (_, i) => ({
                              id: `u${i + 1}`,
                              role: i === 0 ? role : "member",
                            })),
                          }),
                    )
                  : url === "/api/v1/peers" && peers
                    ? Response.json(peers)
                    : url === "/api/v1/accounts"
                      ? Response.json([
                          { id: "a1", name: "Checking" },
                          { id: "a2", name: "Savings" },
                        ])
                      : url === "/api/v1/categories"
                        ? Response.json([
                            { key: "food", name: foodName, categories: [] },
                            {
                              key: "income",
                              name: "Income",
                              categories: [
                                { key: "income.paycheck", name: "Paycheck" },
                                { key: "income.interest", name: "Interest" },
                              ],
                            },
                          ])
                        : url === "/api/v1/tags"
                          ? Response.json([
                              { id: "t1", name: "Trip", color: "sky" },
                              { id: "t2", name: "Work", color: "rose" },
                            ])
                          : Response.json([])),
  );
  vi.stubGlobal("fetch", fetch);
  vi.stubGlobal("ResizeObserver", NoResize);
  const router = createMemoryRouter(
    [
      { path: "/reports", element: <ReportsPage /> },
      { path: "/elsewhere", element: <p>Elsewhere</p> },
      { path: "/reports/recaps", element: <p>Recaps page</p> },
    ],
    { initialEntries: [path] },
  );
  render(
    <QueryClientProvider client={new QueryClient()}>
      <RouterProvider router={router} />
    </QueryClientProvider>,
  );
  const calls = (method: string, prefix = "/api/v1/reports") =>
    fetch.mock.calls
      .filter(
        ([url, init]) => init?.method === method && url.startsWith(prefix),
      )
      .map(([url, init]) => ({
        url,
        body: init?.body ? JSON.parse(String(init.body)) : undefined,
      }));
  const puts = () => calls("PUT", "/api/v1/reports/layout").map((c) => c.body);
  const search = () => new URLSearchParams(router.state.location.search);
  return {
    router,
    fetch,
    puts,
    calls,
    search,
    releaseReport,
    releaseHousehold,
  };
}

const order = () =>
  [...document.querySelectorAll("section[data-section]")].map((s) =>
    s.getAttribute("data-section"),
  );
/** The Spending view's switch, on the Where it went card. */
const spendingRadio = (name: string) =>
  within(
    within(
      document.querySelector<HTMLElement>('section[data-section="spending"]')!,
    ).getByRole("region", { name: "Where it went" }),
  ).getByRole("radio", { name });

/** The Top merchants card's own switch. */
const merchantsRadio = (name: string) =>
  within(screen.getByRole("region", { name: "Top merchants" })).getByRole(
    "radio",
    { name },
  );

const viewRadio = (section: string, name: string) =>
  within(
    document.querySelector(`section[data-section="${section}"]`)!,
  ).getByRole("radio", { name });

/** Opens Filters ▾, where the pickers and Household / Just me live. */
const openFilters = () =>
  userEvent.click(screen.getByRole("button", { name: /^Filters/ }));

/** Waits for the default tab (Cash flow) to show its section. */
const loaded = () =>
  screen.findByRole("heading", { name: "Income and spending" });

afterEach(() => {
  localStorage.clear();
  vi.useRealTimers();
  vi.unstubAllGlobals();
  vi.restoreAllMocks();
});

describe("ReportsPage hash links", () => {
  it("tagFiltersNarrowEveryRequestAndClearAsChips", async () => {
    const { calls, search } = renderAt("/reports");
    await screen.findByRole("tab", { name: "Cash flow" });
    await openFilters();
    await userEvent.click(screen.getByRole("button", { name: "Tags" }));
    await userEvent.click(
      await screen.findByRole("checkbox", { name: "Trip" }),
    );
    await userEvent.click(screen.getByRole("checkbox", { name: "Untagged" }));

    expect(search().getAll("tagId")).toEqual(["t1"]);
    expect(search().get("untagged")).toBe("true");
    expect(
      screen.getByRole("button", { name: "Filters · 2" }),
    ).toBeInTheDocument();
    await vi.waitFor(() => {
      const urls = calls("GET").map((c) => c.url);
      for (const path of ["?", "/transactions?", "/transactions/summary?"])
        expect(
          urls.some(
            (url) =>
              url.startsWith(`/api/v1/reports${path}`) &&
              url.includes("tagId=t1&untagged=true"),
          ),
          path,
        ).toBe(true);
    });
    expect(screen.getByTestId("print-title")).toHaveTextContent(
      "Tag: Trip · Untagged",
    );

    await userEvent.click(
      screen.getByRole("button", { name: "Remove filter: Untagged" }),
    );
    expect(search().has("untagged")).toBe(false);
    await userEvent.click(
      screen.getByRole("button", { name: "Remove filter: Trip" }),
    );
    expect(search().has("tagId")).toBe(false);
  });

  it("aDeletedTagInTheAddressIsNamedSoItCanBeRemoved", async () => {
    renderAt("/reports?tagId=gone");
    expect(
      await screen.findByRole("button", {
        name: "Remove filter: Deleted tag",
      }),
    ).toBeInTheDocument();
  });

  it("scrollsToTheSectionNamedInTheHash", async () => {
    const scroll = vi.fn();
    Element.prototype.scrollIntoView = scroll;
    renderAt("/reports#report-section-compare");
    await screen.findByRole("heading", { name: "How you compare" });
    await vi.waitFor(() => expect(scroll).toHaveBeenCalled());
    expect(document.activeElement?.id).toBe("report-section-compare");
  });
});

describe("ReportsPage hash links (once)", () => {
  it("hashScrollsOnlyOnce", async () => {
    const scroll = vi.fn();
    Element.prototype.scrollIntoView = scroll;
    const { router } = renderAt(
      "/reports?period=month&at=2026-11#report-section-compare",
    );
    await vi.waitFor(() => expect(scroll).toHaveBeenCalledTimes(1));
    await router.navigate(
      "/reports?period=month&at=2026-10#report-section-compare",
    );
    await vi.waitFor(() =>
      expect(router.state.location.search).toContain("2026-10"),
    );
    await new Promise((r) => setTimeout(r, 50));
    expect(scroll).toHaveBeenCalledTimes(1);
  });
});

describe("ReportsPage print", () => {
  it("printCallsTheBrowsersPrint", async () => {
    const print = vi.fn();
    renderAt("/reports?period=month&at=2026-11");
    vi.stubGlobal("print", print);
    await loaded();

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
    await loaded();

    const charts: [string, string[]][] = [
      ["Cash flow", ["cash-flow", "income-spending"]],
      ["Spending", ["spending"]],
      ["Income", ["income"]],
      ["Net worth", ["net-worth"]],
    ];
    for (const [name, expected] of charts) {
      await userEvent.click(screen.getByRole("tab", { name }));
      // Only the open tab is on the page, so print shows that tab alone.
      expect(order(), name).toEqual(expected);
      // On screen each shows its chart; the table is there for print.
      for (const section of document.querySelectorAll("section[data-section]"))
        expect(
          within(section as HTMLElement).getAllByRole("table", {
            hidden: true,
          }).length,
          section.getAttribute("data-section") ?? "",
        ).toBeGreaterThan(0);
    }
  });
});

describe("ReportsPage income and spending", () => {
  const section = () =>
    document.querySelector<HTMLElement>(
      'section[data-section="income-spending"]',
    )!;
  const headers = () =>
    within(section())
      .getAllByRole("columnheader")
      .map((h) => h.textContent);

  it("spendingShowsByDayBeforeAnyIncome", async () => {
    const buckets = [
      {
        start: "2026-11-01",
        end: "2026-11-01",
        income: "0.00",
        spending: "40.00",
        saved: "-40.00",
        savedSoFar: "-40.00",
      },
    ];
    renderAt("/reports", {
      incomeSpending: { months: [], noIncome: true, unit: "day", buckets },
    });
    await loaded();

    expect(within(section()).getByRole("figure")).toBeInTheDocument();
    expect(within(section()).getByText("By day")).toBeInTheDocument();
    expect(screen.queryByText("No income in this period.")).toBeNull();
  });

  it("aMonthWithoutIncomeStillSaysSo", async () => {
    renderAt("/reports", {
      incomeSpending: { ...report.incomeSpending, noIncome: true },
    });
    await loaded();

    expect(screen.getByText("No income in this period.")).toBeInTheDocument();
    expect(within(section()).queryByRole("figure")).toBeNull();
  });

  it("anEmptyDayViewSaysThereWasNoIncome", async () => {
    const zero = "0.00";
    renderAt("/reports", {
      incomeSpending: {
        months: [],
        noIncome: true,
        unit: "day",
        buckets: [
          {
            start: "2026-11-01",
            end: "2026-11-01",
            income: zero,
            spending: zero,
            saved: zero,
            savedSoFar: zero,
          },
        ],
      },
    });
    await loaded();

    expect(screen.getByText("No income in this period.")).toBeInTheDocument();
  });

  it("theTableFollowsTheUnit", async () => {
    renderAt("/reports", {
      incomeSpending: {
        months: [],
        noIncome: false,
        unit: "week",
        buckets: [
          {
            start: "2026-11-23",
            end: "2026-11-29",
            income: "100.00",
            spending: "40.00",
            saved: "60.00",
            savedSoFar: "160.00",
          },
          { start: "2026-11-30", end: "2026-11-30" },
        ],
      },
    });
    await loaded();
    await userEvent.click(viewRadio("income-spending", "Table"));

    expect(headers()).toEqual([
      "Week",
      "Income",
      "Spending",
      "Saved",
      "Saved so far",
    ]);
    // The header and one week; the week to come isn't listed.
    expect(within(section()).getAllByRole("row")).toHaveLength(2);
    expect(within(section()).getByText("$160")).toBeInTheDocument();
  });

  it("theYearTableKeepsTheSavingsRate", async () => {
    renderAt("/reports", {
      incomeSpending: {
        months: [],
        noIncome: false,
        unit: "year",
        buckets: [
          {
            start: "2024-06-15",
            end: "2024-12-31",
            income: "100.00",
            spending: "40.00",
            saved: "60.00",
            savedSoFar: "60.00",
            savingsRate: 60,
          },
        ],
      },
    });
    await loaded();
    await userEvent.click(viewRadio("income-spending", "Table"));

    expect(headers()).toEqual([
      "Year",
      "Income",
      "Spending",
      "Saved",
      "Savings rate",
    ]);
    expect(
      within(section()).getByRole("rowheader", { name: "2024" }),
    ).toBeInTheDocument();
  });
});

describe("ReportsPage tabs", () => {
  const tab = (name: string) => screen.getByRole("tab", { name });

  it("opensOnCashFlowByDefault", async () => {
    renderAt("/reports");
    await screen.findByRole("heading", {
      name: "Income and spending",
    });

    expect(tab("Cash flow")).toHaveAttribute("aria-selected", "true");
    // The flow diagram comes first on Cash flow, above income and spending over time.
    expect(order()).toEqual(["cash-flow", "income-spending"]);
    expect(screen.getByRole("tabpanel")).toHaveAccessibleName("Cash flow");
  });

  it("arrowKeysMoveBetweenTabs", async () => {
    const { search } = renderAt("/reports");
    await screen.findByRole("heading", {
      name: "Income and spending",
    });

    tab("Cash flow").focus();
    await userEvent.keyboard("{ArrowRight}");
    expect(tab("Spending")).toHaveAttribute("aria-selected", "true");
    expect(tab("Spending")).toHaveFocus();
    expect(search().get("tab")).toBe("spending");

    await userEvent.keyboard("{End}");
    expect(tab("Compare")).toHaveAttribute("aria-selected", "true");
    expect(tab("Compare")).toHaveFocus();
    // Roving tabindex: only the selected tab is in the Tab order.
    expect(tab("Compare")).toHaveAttribute("tabindex", "0");
    expect(tab("Cash flow")).toHaveAttribute("tabindex", "-1");
  });

  it("tabInTheUrlOpensThatTab", async () => {
    renderAt("/reports?tab=spending");

    expect(
      await screen.findByRole("heading", { name: "Spending" }),
    ).toBeInTheDocument();
    expect(
      screen.queryByRole("heading", { name: "Where your money went" }),
    ).not.toBeInTheDocument();
    expect(tab("Spending")).toHaveAttribute("aria-selected", "true");
    expect(
      screen.queryByRole("tab", { name: "Sankey" }),
    ).not.toBeInTheDocument();
  });

  it("anUnknownTabInTheUrlOpensTheDefault", async () => {
    renderAt("/reports?tab=nope");

    await screen.findByRole("heading", {
      name: "Income and spending",
    });
    expect(tab("Cash flow")).toHaveAttribute("aria-selected", "true");
  });

  it("oldSectionLinkOpensItsTab", async () => {
    Element.prototype.scrollIntoView = vi.fn();
    renderAt("/reports#report-section-assets");

    expect(
      await screen.findByRole("heading", { name: "Assets" }),
    ).toBeInTheDocument();
    expect(screen.getByRole("heading", { name: "Debt" })).toBeInTheDocument();
    expect(tab("Net worth")).toHaveAttribute("aria-selected", "true");
  });

  it("anOldSectionLinksTabSurvivesTheFirstChange", async () => {
    Element.prototype.scrollIntoView = vi.fn();
    const { search } = renderAt("/reports#report-section-spending");
    await screen.findByRole("heading", { name: "Spending" });

    await userEvent.click(
      screen.getByRole("button", { name: "Previous month" }),
    );

    await vi.waitFor(() => expect(search().get("period")).toBe("month"));
    expect(tab("Spending")).toHaveAttribute("aria-selected", "true");
    expect(search().get("tab")).toBe("spending");
  });

  it("compareRowOpensItsSectionsTab", async () => {
    const group = { ageBand: "all", householdType: "all", unit: "household" };
    Element.prototype.scrollIntoView = vi.fn();
    renderAt("/reports?tab=compare", {
      peers: {
        usOnly: false,
        requested: group,
        netWorth: {
          group,
          percentile: 68,
          median: "135000.00",
          currency: "USD",
          source: "SIPP",
          surveyYear: 2025,
        },
      },
    });
    // A row opens to its sentence and a link to the tab behind it.
    await userEvent.click(
      await screen.findByRole("button", { name: /^Net worth, 68th/ }),
    );
    await userEvent.click(
      screen.getByRole("link", { name: "See Net worth →" }),
    );

    expect(tab("Net worth")).toHaveAttribute("aria-selected", "true");
    expect(
      await screen.findByRole("heading", { name: "Net worth" }),
    ).toBeInTheDocument();
  });

  it("aSavedReportOpensOnItsTab", async () => {
    renderAt("/reports?report=r1", {
      saved: {
        r1: monthly({
          setup: {
            sections: defaultSections,
            period: relativeMonth,
            tab: "net_worth",
          },
        }),
      },
    });
    await screen.findByText("Monthly check-in");
    await screen.findByRole("heading", { name: "Net worth" });
    expect(tab("Net worth")).toHaveAttribute("aria-selected", "true");

    await userEvent.click(tab("Spending"));

    expect(tab("Spending")).toHaveAttribute("aria-selected", "true");
    expect(screen.queryByText("Unsaved changes")).not.toBeInTheDocument();
  });

  it("openingAnOldSavedReportOpensCashFlow", async () => {
    localStorage.setItem("reports-tab", "net_worth");
    renderAt("/reports?report=r1", { saved: { r1: monthly() } });
    await screen.findByText("Monthly check-in");
    await screen.findByRole("heading", {
      name: "Income and spending",
    });

    expect(tab("Cash flow")).toHaveAttribute("aria-selected", "true");
    localStorage.clear();
  });

  it("withNoTabAndNoReportTheBrowsersLastTabOpens", async () => {
    localStorage.setItem("reports-tab", "net_worth");
    renderAt("/reports");

    await screen.findByRole("heading", { name: "Net worth" });
    expect(tab("Net worth")).toHaveAttribute("aria-selected", "true");
    localStorage.clear();
  });

  it("tabSwitchSendsNoLayoutSave", async () => {
    const { puts } = renderAt("/reports");
    await screen.findByRole("heading", {
      name: "Income and spending",
    });

    await userEvent.click(tab("Spending"));
    await userEvent.click(tab("Net worth"));
    await new Promise((resolve) => setTimeout(resolve, 800));

    expect(puts()).toHaveLength(0);
  });

  it("savingStoresTheOpenTab", async () => {
    const { calls } = renderAt("/reports?tab=net_worth");
    await screen.findByRole("heading", { name: "Net worth" });

    await userEvent.click(screen.getByRole("button", { name: "Save" }));
    await userEvent.type(
      screen.getByRole("textbox", { name: "Name" }),
      "Wealth{Enter}",
    );

    await vi.waitFor(() => expect(calls("POST")).toHaveLength(1));
    expect(calls("POST")[0].body.setup.tab).toBe("net_worth");
  });

  it("thePrintTitleNamesTheTab", async () => {
    renderAt("/reports?tab=net_worth");
    await screen.findByRole("heading", { name: "Net worth" });

    expect(screen.getByTestId("print-title")).toHaveTextContent(
      "Ranked Finance report · Net worth",
    );
  });
});

describe("ReportsPage header line", () => {
  it("thePeriodSitsAboveTheTabs", async () => {
    renderAt("/reports");
    await loaded();

    // The period changes every tab, so it comes before them in reading order.
    const period = screen.getByRole("button", { name: "Previous month" });
    const tablist = screen.getByRole("tablist");
    expect(
      period.compareDocumentPosition(tablist) &
        Node.DOCUMENT_POSITION_FOLLOWING,
    ).toBeTruthy();
    expect(tablist).not.toContainElement(period);
  });

  it("theRankLineShowsOnlyOnCompare", async () => {
    renderAt("/reports");
    await loaded();
    expect(
      screen.queryByRole("region", { name: "Your rank" }),
    ).not.toBeInTheDocument();

    await userEvent.click(screen.getByRole("tab", { name: "Compare" }));

    // The rank card lives inside How you compare, said once.
    const compare = within(screen.getByRole("tabpanel")).getByRole("region", {
      name: "How you compare",
    });
    expect(
      within(compare).getByRole("region", { name: "Your rank" }),
    ).toBeInTheDocument();
    expect(screen.getAllByRole("region", { name: "Your rank" })).toHaveLength(
      1,
    );
  });

  it("filtersLiveBehindOneButton", async () => {
    renderAt("/reports");
    await loaded();
    expect(
      screen.queryByRole("button", { name: "Accounts" }),
    ).not.toBeInTheDocument();

    await userEvent.click(screen.getByRole("button", { name: "Filters" }));
    await userEvent.click(screen.getByRole("button", { name: "Accounts" }));
    await userEvent.click(
      await screen.findByRole("checkbox", { name: /Checking/ }),
    );

    expect(
      await screen.findByRole("button", { name: "Filters · 1" }),
    ).toBeInTheDocument();
    const chip = screen.getByRole("button", {
      name: "Remove filter: Checking",
    });
    await userEvent.click(chip);
    expect(
      await screen.findByRole("button", { name: "Filters" }),
    ).toBeInTheDocument();
  });

  it("escapeClosesFiltersAndReturnsFocus", async () => {
    renderAt("/reports");
    await loaded();
    const button = screen.getByRole("button", { name: "Filters" });

    await userEvent.click(button);
    expect(button).toHaveAttribute("aria-expanded", "true");
    expect(screen.getByRole("button", { name: "Accounts" })).toBeVisible();
    await userEvent.keyboard("{Escape}");

    expect(button).toHaveAttribute("aria-expanded", "false");
    expect(
      screen.queryByRole("button", { name: "Accounts" }),
    ).not.toBeInTheDocument();
    expect(button).toHaveFocus();
  });

  it("escapeInsideAPickerClosesOnlyThePicker", async () => {
    renderAt("/reports");
    await loaded();

    await userEvent.click(screen.getByRole("button", { name: "Filters" }));
    const accounts = screen.getByRole("button", { name: "Accounts" });
    await userEvent.click(accounts);
    await screen.findByRole("checkbox", { name: /Checking/ });
    await userEvent.keyboard("{Escape}");

    expect(
      screen.queryByRole("checkbox", { name: /Checking/ }),
    ).not.toBeInTheDocument();
    expect(accounts).toHaveFocus();
    expect(screen.getByRole("button", { name: "Filters" })).toHaveAttribute(
      "aria-expanded",
      "true",
    );
  });

  it("aClickOutsideClosesFilters", async () => {
    renderAt("/reports");
    await loaded();
    await userEvent.click(screen.getByRole("button", { name: "Filters" }));

    await userEvent.click(
      screen.getByRole("heading", { name: "Income and spending" }),
    );

    expect(
      screen.queryByRole("button", { name: "Accounts" }),
    ).not.toBeInTheDocument();
  });
});

describe("ReportsPage layout", () => {
  it("layoutChangesAreSavedOnce", async () => {
    const { puts } = renderAt("/reports", { layout: chartSections });
    await loaded();
    // The clock also ticks on its own, so Testing Library's waits still finish.
    vi.useFakeTimers({ shouldAdvanceTime: true });
    const user = userEvent.setup({ delay: null });

    await user.click(viewRadio("income-spending", "Table"));
    await user.click(screen.getByRole("tab", { name: "Spending" }));
    await user.click(spendingRadio("Donut"));
    expect(puts()).toHaveLength(0);
    await act(() => vi.advanceTimersByTimeAsync(500));
    vi.useRealTimers();

    await vi.waitFor(() => expect(puts()).toHaveLength(1));
    const views = Object.fromEntries(
      puts()[0].setup.sections.map((s: { key: string; view: string }) => [
        s.key,
        s.view,
      ]),
    );
    expect(views.income_spending).toBe("table");
    expect(views.spending).toBe("donut");
    expect(puts()[0].setup).not.toHaveProperty("tab");
  });
  it("theNetWorthViewIsKeptInYourLayoutAndInASavedReport", async () => {
    const { puts, calls } = renderAt("/reports?tab=net_worth");
    await screen.findByRole("heading", { name: "Net worth" });
    const netWorth = () =>
      within(
        document.querySelector(
          'section[data-section="net-worth"]',
        ) as HTMLElement,
      );
    expect(
      netWorth()
        .getAllByRole("radio")
        .map((r) => (r as HTMLInputElement).labels?.[0]?.textContent),
    ).toEqual(["Chart", "By type", "Table"]);
    expect(netWorth().getByRole("radio", { name: "Chart" })).toBeChecked();

    await userEvent.click(netWorth().getByRole("radio", { name: "By type" }));
    await vi.waitFor(() => expect(puts()).toHaveLength(1), { timeout: 3000 });
    expect(
      puts()[0].setup.sections.find(
        (s: { key: string }) => s.key === "net_worth",
      ).view,
    ).toBe("by_type");

    await userEvent.click(screen.getByRole("button", { name: "Save" }));
    await userEvent.type(
      screen.getByRole("textbox", { name: "Name" }),
      "Wealth{Enter}",
    );
    await vi.waitFor(() => expect(calls("POST")).toHaveLength(1));
    expect(
      calls("POST")[0].body.setup.sections.find(
        (s: { key: string }) => s.key === "net_worth",
      ).view,
    ).toBe("by_type");
  });

  it("aFailedLayoutSaveKeepsTheChangeAndOffersRetry", async () => {
    const { puts } = renderAt("/reports", { saveStatus: 500 });
    await loaded();

    await userEvent.click(viewRadio("income-spending", "Table"));

    const retry = await screen.findByRole(
      "button",
      { name: "Retry" },
      { timeout: 3000 },
    );
    expect(viewRadio("income-spending", "Table")).toBeChecked();
    await userEvent.click(retry);
    await vi.waitFor(() => expect(puts()).toHaveLength(2));
    expect(viewRadio("income-spending", "Table")).toBeChecked();
  });
  it("spendingViewInTheUrlBeatsTheLayout", async () => {
    renderAt("/reports?tab=spending&spendingView=table", {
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

  it("urlMerchantsViewBeatsTheLayout", async () => {
    const layout = sections(
      ["cash_flow"],
      ["spending"],
      ["income_spending"],
      ["net_worth"],
    ).map((s) =>
      s.key === "spending" ? { ...s, cardViews: { merchants: "table" } } : s,
    );
    renderAt("/reports?tab=spending&merchantsView=donut", { layout });
    await screen.findByRole("heading", { name: "Spending" });
    expect(merchantsRadio("Donut")).toBeChecked();
    document.body.innerHTML = "";

    renderAt("/reports?tab=spending", { layout });
    await screen.findByRole("heading", { name: "Spending" });
    expect(
      merchantsRadio("Table"),
      "the layout's, with none in the URL",
    ).toBeChecked();
  });

  it("anInvalidSpendingViewInTheUrlLeavesTheLayoutsView", async () => {
    renderAt("/reports?tab=spending&spendingView=garbage", {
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

  it("aLayoutChangeJustBeforeLeavingThePageIsStillSaved", async () => {
    const { puts, router } = renderAt("/reports", { layout: chartSections });
    await loaded();
    vi.useFakeTimers({ shouldAdvanceTime: true });
    const user = userEvent.setup({ delay: null });

    await user.click(viewRadio("income-spending", "Table"));
    expect(puts()).toHaveLength(0);
    await act(() => router.navigate("/elsewhere"));
    vi.useRealTimers();

    await vi.waitFor(() => expect(puts()).toHaveLength(1));
    expect(
      puts()[0].setup.sections.find(
        (s: { key: string }) => s.key === "income_spending",
      ).view,
    ).toBe("table");
  });
  it("aLayoutChangeJustBeforeOpeningASavedReportIsStillSaved", async () => {
    const { puts, search } = renderAt("/reports", {
      layout: chartSections,
      saved: { r1: monthly() },
    });
    await loaded();
    vi.useFakeTimers({ shouldAdvanceTime: true });
    const user = userEvent.setup({ delay: null });

    await user.click(viewRadio("income-spending", "Table"));
    await user.click(savedMenu());
    await user.click(
      await within(
        screen.getByRole("menu", { name: "Saved reports" }),
      ).findByRole("menuitemradio", { name: "Monthly check-in" }),
    );
    await vi.waitFor(() => expect(search().get("report")).toBe("r1"));
    vi.useRealTimers();

    await vi.waitFor(() => expect(puts()).toHaveLength(1));
    expect(
      puts()[0].setup.sections.find(
        (s: { key: string }) => s.key === "income_spending",
      ).view,
    ).toBe("table");
  });
  it("theLayoutsSpendingViewShowsWhenTheUrlHasNone", async () => {
    renderAt("/reports?tab=spending", {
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

  it("hiddenFlagsNoLongerHideASection", async () => {
    renderAt("/reports?tab=spending", {
      layout: sections(
        ["net_worth"],
        ["spending", true],
        ["cash_flow"],
        ["income_spending"],
      ),
    });

    // Stored hidden flags are kept for older clients but no longer drive the page.
    expect(
      await screen.findByRole("heading", { name: "Spending" }),
    ).toBeInTheDocument();
    expect(order()).toEqual(["spending"]);
  });
});

const relativeMonth = { kind: "relative", unit: "month" };
const monthly = (extra: Partial<StoredReport> = {}): StoredReport => ({
  name: "Monthly check-in",
  setup: { sections: defaultSections, period: relativeMonth },
  ...extra,
});
const savedMenu = () => screen.getByRole("button", { name: "Saved reports" });
const openSavedMenu = async () => {
  await userEvent.click(savedMenu());
  return screen.getByRole("menu", { name: "Saved reports" });
};

describe("ReportsPage saving the period", () => {
  const saveDialog = async (path: string) => {
    renderAt(path);
    await loaded();
    await userEvent.click(screen.getByRole("button", { name: "Save" }));
    return screen.getByRole("dialog");
  };

  it("savingOpensWithTheRightPeriodDefault: the current month opens relative", async () => {
    const dialog = await saveDialog("/reports");
    expect(
      within(dialog).getByRole("checkbox", { name: "Keep the current period" }),
    ).not.toBeChecked();
    expect(
      within(dialog).getByText("Opens to the current month"),
    ).toBeInTheDocument();
  });

  it("savingOpensWithTheRightPeriodDefault: a past month stays fixed", async () => {
    const dialog = await saveDialog("/reports?period=month&at=2026-11");
    expect(
      within(dialog).getByRole("checkbox", { name: "Keep the current period" }),
    ).toBeChecked();
    expect(
      within(dialog).getByText("Always November 2026"),
    ).toBeInTheDocument();
  });

  it("saveWaitsForTodaySoTheCurrentPeriodIsNotFixedByMistake", async () => {
    const { calls, releaseReport } = renderAt("/reports", {
      holdReport: true,
    });
    await userEvent.click(await screen.findByRole("button", { name: "Save" }));
    const dialog = screen.getByRole("dialog");
    const save = within(dialog).getByRole("button", { name: "Save" });
    expect(save).toBeDisabled();
    await userEvent.type(
      within(dialog).getByRole("textbox", { name: "Name" }),
      "Too soon{Enter}",
    );
    expect(calls("POST")).toHaveLength(0);

    await act(async () => releaseReport());
    await vi.waitFor(() => expect(save).toBeEnabled());
    // Once today is known, the current month defaults to moving with the calendar.
    expect(
      within(dialog).getByRole("checkbox", { name: "Keep the current period" }),
    ).not.toBeChecked();
  });

  it("savingOpensWithTheRightPeriodDefault: custom dates stay fixed", async () => {
    const dialog = await saveDialog("/reports?from=2026-01-05&to=2026-02-10");
    expect(
      within(dialog).getByRole("checkbox", { name: "Keep the current period" }),
    ).toBeChecked();
  });
});

describe("ReportsPage saved reports", () => {
  it("saveAddsItToTheMenuAndOpensIt", async () => {
    const { calls, search } = renderAt("/reports?accountId=a1");
    await loaded();

    await userEvent.click(screen.getByRole("button", { name: "Save" }));
    await userEvent.type(
      screen.getByRole("textbox", { name: "Name" }),
      "Monthly check-in{Enter}",
    );

    await vi.waitFor(() => expect(search().get("report")).toBe("r1"));
    expect(calls("POST")[0].body).toEqual({
      name: "Monthly check-in",
      setup: {
        sections: defaultSections,
        period: relativeMonth,
        scope: "household",
        filters: {
          accounts: ["a1"],
          categories: [],
          merchants: [],
          tags: [],
          untagged: false,
        },
        tab: "cash_flow",
        cards: defaultCards,
      },
    });
    expect(screen.queryByRole("dialog")).not.toBeInTheDocument();
    const menu = await openSavedMenu();
    expect(
      await within(menu).findByRole("menuitemradio", {
        name: "Monthly check-in",
        checked: true,
      }),
    ).toBeInTheDocument();
    expect(screen.queryByText("Unsaved changes")).not.toBeInTheDocument();
  });

  it("savingAPastPeriodAsRelativeOpensItAsSaved", async () => {
    const { calls, search } = renderAt("/reports?period=month&at=2026-11");
    await loaded();

    await userEvent.click(screen.getByRole("button", { name: "Save" }));
    const dialog = screen.getByRole("dialog");
    await userEvent.click(
      within(dialog).getByRole("checkbox", { name: "Keep the current period" }),
    );
    expect(
      within(dialog).getByText("Opens to the current month"),
    ).toBeInTheDocument();
    await userEvent.type(
      within(dialog).getByRole("textbox", { name: "Name" }),
      "This month{Enter}",
    );

    await vi.waitFor(() => expect(search().get("report")).toBe("r1"));
    expect(calls("POST")[0].body.setup.period).toEqual(relativeMonth);
    // It opens to the current month, as stored, so nothing is unsaved.
    expect(search().get("at")).toBeNull();
    expect(await screen.findByText("This month")).toBeInTheDocument();
    expect(screen.queryByText("Unsaved changes")).not.toBeInTheDocument();
  });

  it("openingASavedReportAppliesEverything", async () => {
    const { search, fetch, puts } = renderAt("/reports", {
      saved: {
        r1: {
          name: "November",
          setup: {
            sections: sections(
              ["net_worth"],
              ["spending", false, "table"],
              ["cash_flow", true],
              ["income_spending", false, "table"],
            ),
            period: { kind: "fixed", range: "month:2026-11" },
            filters: {
              accounts: ["a1"],
              categories: [],
              merchants: ["starbucks"],
            },
          },
        },
      },
    });
    await loaded();

    const menu = await openSavedMenu();
    await userEvent.click(
      await within(menu).findByRole("menuitemradio", { name: "November" }),
    );

    await vi.waitFor(() => expect(search().get("report")).toBe("r1"));
    expect(search().get("period")).toBe("month");
    expect(search().get("at")).toBe("2026-11");
    expect(search().getAll("accountId")).toEqual(["a1"]);
    expect(search().getAll("merchantKey")).toEqual(["starbucks"]);
    expect(search().get("spendingView")).toBe("table");
    // Saved before tabs, so it opens on Cash flow, with each section's saved view.
    expect(search().has("tab")).toBe(false);
    await vi.waitFor(() =>
      expect(viewRadio("income-spending", "Table")).toBeChecked(),
    );
    await userEvent.click(screen.getByRole("tab", { name: "Spending" }));
    expect(spendingRadio("Table")).toBeChecked();
    expect(
      fetch.mock.calls.some(([url]) =>
        String(url).includes("range=month%3A2026-11"),
      ),
    ).toBe(true);
    expect(screen.getByText("November")).toBeInTheDocument();
    expect(screen.queryByText("Unsaved changes")).not.toBeInTheDocument();
    expect(puts()).toHaveLength(0);
  });

  it("unsavedChangesUpdateAndSaveAsNew", async () => {
    const { calls, search } = renderAt("/reports?report=r1", {
      saved: { r1: monthly() },
    });
    await loaded();
    expect(await screen.findByText("Monthly check-in")).toBeInTheDocument();
    expect(screen.queryByText("Unsaved changes")).not.toBeInTheDocument();

    await userEvent.click(
      screen.getByRole("button", { name: "Previous month" }),
    );
    expect(await screen.findByText("Unsaved changes")).toBeInTheDocument();

    await userEvent.click(screen.getByRole("button", { name: "Update" }));
    await vi.waitFor(() =>
      expect(screen.queryByText("Unsaved changes")).not.toBeInTheDocument(),
    );
    const update = calls("PUT", "/api/v1/reports/saved/r1");
    expect(update).toHaveLength(1);
    expect(update[0].body.setup.period).toEqual({
      kind: "fixed",
      range: "month:2026-11",
    });

    await userEvent.click(
      screen.getByRole("button", { name: "Previous month" }),
    );
    await userEvent.click(
      await screen.findByRole("button", { name: "Save as new" }),
    );
    await userEvent.type(
      within(screen.getByRole("dialog")).getByRole("textbox", { name: "Name" }),
      "October{Enter}",
    );

    await vi.waitFor(() => expect(search().get("report")).toBe("r2"));
    expect(calls("POST")[0].body.name).toBe("October");
    expect(search().get("at")).toBe("2026-10");
    expect(await screen.findByText("October")).toBeInTheDocument();
    expect(screen.queryByText("Unsaved changes")).not.toBeInTheDocument();
  });

  it("reloadKeepsUnsavedChanges", async () => {
    const { calls, search, fetch } = renderAt(
      "/reports?report=r1&period=month&at=2026-11",
      { saved: { r1: monthly() } },
    );
    await loaded();

    expect(await screen.findByText("Unsaved changes")).toBeInTheDocument();
    expect(search().get("at")).toBe("2026-11");
    expect(search().get("report")).toBe("r1");
    expect(
      fetch.mock.calls.some(([url]) =>
        String(url).includes("range=month%3A2026-11"),
      ),
    ).toBe(true);
    expect(calls("PUT")).toHaveLength(0);
    expect(calls("POST")).toHaveLength(0);
  });

  it("droppedFilterNotice", async () => {
    renderAt("/reports?report=r1", {
      saved: { r1: monthly({ droppedFilters: 1 }) },
    });

    expect(
      await screen.findByText("1 filter no longer applies"),
    ).toBeInTheDocument();
    expect(screen.queryByText("Unsaved changes")).not.toBeInTheDocument();
  });

  it("printTitleNamesTheOpenReport", async () => {
    renderAt("/reports?report=r1", { saved: { r1: monthly() } });

    const title = await screen.findByTestId("print-title");
    await vi.waitFor(() =>
      expect(title).toHaveTextContent(
        "Ranked Finance report: Monthly check-in",
      ),
    );
  });

  it("renameAndDelete", async () => {
    const { calls, search } = renderAt("/reports?report=r1", {
      saved: {
        r1: monthly(),
        r2: { name: "Other", setup: { sections: defaultSections } },
      },
    });
    await screen.findByText("Monthly check-in");

    let menu = await openSavedMenu();
    await userEvent.click(
      within(menu).getByRole("menuitem", { name: "Rename" }),
    );
    const name = within(screen.getByRole("dialog")).getByRole("textbox", {
      name: "Name",
    });
    expect(name).toHaveValue("Monthly check-in");
    await userEvent.clear(name);
    await userEvent.type(name, "other{Enter}");
    expect(
      await screen.findByText(
        "This household already has a report called 'other'",
      ),
    ).toBeInTheDocument();
    expect(screen.getByRole("dialog")).toBeInTheDocument();
    await userEvent.keyboard("{Escape}");

    menu = await openSavedMenu();
    await userEvent.click(
      within(menu).getByRole("menuitem", { name: "Delete" }),
    );
    const confirm = screen.getByRole("dialog", {
      name: "Delete Monthly check-in?",
    });
    await userEvent.click(
      within(confirm).getByRole("button", { name: "Delete" }),
    );

    await vi.waitFor(() => expect(search().get("report")).toBeNull());
    expect(calls("DELETE")).toHaveLength(1);
    menu = await openSavedMenu();
    expect(
      within(menu).getByRole("menuitemradio", {
        name: "Reports (your layout)",
        checked: true,
      }),
    ).toBeInTheDocument();
    await vi.waitFor(() =>
      expect(
        within(menu).queryByRole("menuitemradio", { name: "Monthly check-in" }),
      ).not.toBeInTheDocument(),
    );
  });

  it("theReportsLinkAsksBeforeClosingAReportWithChanges", async () => {
    const { router, search } = renderAt("/reports?report=r1", {
      saved: { r1: monthly() },
    });
    await screen.findByText("Monthly check-in");
    await userEvent.click(
      screen.getByRole("button", { name: "Previous month" }),
    );
    await screen.findByText("Unsaved changes");

    // Changes within the open report never ask.
    await userEvent.click(
      screen.getByRole("button", { name: "Previous month" }),
    );
    expect(
      screen.queryByRole("dialog", { name: "Leave without saving?" }),
    ).not.toBeInTheDocument();
    expect(search().get("report")).toBe("r1");

    // The rail's Reports link is the same page without the report.
    await act(() => router.navigate("/reports"));
    const ask = screen.getByRole("dialog", { name: "Leave without saving?" });
    expect(search().get("report")).toBe("r1");
    await userEvent.click(within(ask).getByRole("button", { name: "Leave" }));
    await vi.waitFor(() => expect(search().get("report")).toBeNull());
  });

  it("theRecapsLinkOpensTheRecapsAndAsksBeforeLeavingChanges", async () => {
    const { router } = renderAt("/reports?report=r1", {
      saved: { r1: monthly() },
    });
    await screen.findByText("Monthly check-in");
    await userEvent.click(
      screen.getByRole("button", { name: "Previous month" }),
    );
    await screen.findByText("Unsaved changes");

    await userEvent.click(screen.getByRole("link", { name: "Recaps" }));
    const ask = screen.getByRole("dialog", { name: "Leave without saving?" });
    expect(router.state.location.pathname).toBe("/reports");
    await userEvent.click(within(ask).getByRole("button", { name: "Leave" }));
    expect(await screen.findByText("Recaps page")).toBeInTheDocument();
  });

  it("saveAsNewWithChangesOpensTheNewReportWithoutAsking", async () => {
    const { search } = renderAt("/reports?report=r1", {
      saved: { r1: monthly() },
    });
    await screen.findByText("Monthly check-in");
    await userEvent.click(
      screen.getByRole("button", { name: "Previous month" }),
    );
    await userEvent.click(
      await screen.findByRole("button", { name: "Save as new" }),
    );
    await userEvent.type(
      within(screen.getByRole("dialog")).getByRole("textbox", { name: "Name" }),
      "October{Enter}",
    );

    await vi.waitFor(() => expect(search().get("report")).toBe("r2"));
    expect(
      screen.queryByRole("dialog", { name: "Leave without saving?" }),
    ).not.toBeInTheDocument();
  });

  it("leaveWithoutSavingAsks", async () => {
    const { search, router, calls } = renderAt("/reports?report=r1", {
      saved: {
        r1: monthly(),
        r2: {
          name: "Other",
          setup: { sections: defaultSections, period: relativeMonth },
        },
      },
    });
    await screen.findByText("Monthly check-in");
    await userEvent.click(
      screen.getByRole("button", { name: "Previous month" }),
    );
    await screen.findByText("Unsaved changes");

    const menu = await openSavedMenu();
    await userEvent.click(
      await within(menu).findByRole("menuitemradio", { name: "Other" }),
    );
    const ask = screen.getByRole("dialog", { name: "Leave without saving?" });
    expect(
      within(ask).getByRole("button", { name: "Save" }),
    ).toBeInTheDocument();
    await userEvent.click(within(ask).getByRole("button", { name: "Leave" }));

    await vi.waitFor(() => expect(search().get("report")).toBe("r2"));
    expect(calls("PUT")).toHaveLength(0);

    // Leaving the page with changes asks too.
    await userEvent.click(
      screen.getByRole("button", { name: "Previous month" }),
    );
    await screen.findByText("Unsaved changes");
    await act(() => router.navigate("/elsewhere"));
    expect(
      screen.getByRole("dialog", { name: "Leave without saving?" }),
    ).toBeInTheDocument();
    expect(router.state.location.pathname).toBe("/reports");
  });
});

describe("ReportsPage household or just me", () => {
  const reportCalls = (fetch: ReturnType<typeof renderAt>["fetch"]) =>
    fetch.mock.calls
      .map(([url]) => String(url))
      .filter((url) => url.startsWith("/api/v1/reports?"));

  it("justMeAsksForYourAccountsAndIsRemembered", async () => {
    window.localStorage.removeItem("reports-scope");
    const { fetch, search } = renderAt("/reports");
    await loaded();
    await openFilters();

    await userEvent.click(
      await screen.findByRole("radio", { name: "Just me" }),
    );

    await vi.waitFor(() => expect(search().get("scope")).toBe("me"));
    await vi.waitFor(() =>
      expect(reportCalls(fetch).at(-1)).toContain("scope=me"),
    );
    expect(window.localStorage.getItem("reports-scope")).toBe("me");
    window.localStorage.removeItem("reports-scope");
  });

  it("aOnePersonHouseholdHasNoSwitchAndAsksForJustMe", async () => {
    window.localStorage.setItem("reports-scope", "household");
    const { fetch } = renderAt("/reports?scope=household", { people: 1 });
    await loaded();
    await openFilters();
    expect(screen.getByRole("button", { name: "Accounts" })).toBeVisible();

    expect(screen.queryByRole("radio", { name: "Just me" })).toBeNull();
    expect(screen.queryByRole("radio", { name: "Household" })).toBeNull();
    expect(reportCalls(fetch).length).toBeGreaterThan(0);
    expect(reportCalls(fetch).every((u) => u.includes("scope=me"))).toBe(true);
    // The remembered choice is left for the day the household grows.
    expect(window.localStorage.getItem("reports-scope")).toBe("household");
    window.localStorage.removeItem("reports-scope");
  });

  it("nothingAsksForTheHouseholdWhileItsSizeLoads", async () => {
    window.localStorage.removeItem("reports-scope");
    const { fetch, releaseHousehold } = renderAt("/reports?scope=household", {
      people: 1,
      holdHousehold: true,
    });
    await screen.findByRole("heading", { name: "Reports" });
    await new Promise((resolve) => setTimeout(resolve, 50));
    expect(reportCalls(fetch)).toEqual([]);

    releaseHousehold();
    await loaded();

    expect(reportCalls(fetch).length).toBeGreaterThan(0);
    expect(reportCalls(fetch).every((u) => u.includes("scope=me"))).toBe(true);
  });

  it("aFailedHouseholdReadFallsBackToTheNormalPage", async () => {
    window.localStorage.removeItem("reports-scope");
    const { fetch } = renderAt("/reports", { people: "error" });

    // No retries: the report loads at once, with the switch and the household scope.
    await loaded();
    await openFilters();
    expect(
      await screen.findByRole("radio", { name: "Just me" }),
    ).toBeInTheDocument();
    expect(reportCalls(fetch).at(-1)).toContain("scope=household");
  });

  it("aSavedReportKeepsItsScopeWhenOneUserIsForcedToJustMe", async () => {
    window.localStorage.removeItem("reports-scope");
    const { calls } = renderAt("/reports?report=r1", {
      people: 1,
      saved: {
        r1: {
          name: "Monthly check-in",
          setup: {
            sections: defaultSections,
            period: relativeMonth,
            scope: "household",
          },
        },
      },
    });
    await loaded();
    expect(await screen.findByText("Monthly check-in")).toBeInTheDocument();
    // The forced scope is not a change to the report.
    expect(screen.queryByText("Unsaved changes")).not.toBeInTheDocument();

    await userEvent.click(
      screen.getByRole("button", { name: "Previous month" }),
    );
    await userEvent.click(
      await screen.findByRole("button", { name: "Update" }),
    );
    await vi.waitFor(() =>
      expect(calls("PUT", "/api/v1/reports/saved/r1")).toHaveLength(1),
    );
    expect(calls("PUT", "/api/v1/reports/saved/r1")[0].body.setup.scope).toBe(
      "household",
    );

    await userEvent.click(
      screen.getByRole("button", { name: "Previous month" }),
    );
    await userEvent.click(
      await screen.findByRole("button", { name: "Save as new" }),
    );
    await userEvent.type(
      within(screen.getByRole("dialog")).getByRole("textbox", { name: "Name" }),
      "Copy{Enter}",
    );
    await vi.waitFor(() => expect(calls("POST")).toHaveLength(1));
    expect(calls("POST")[0].body.setup.scope).toBe("household");
  });

  it("aTwoPersonHouseholdStillHasTheSwitch", async () => {
    renderAt("/reports", { people: 2 });
    await loaded();
    await openFilters();

    expect(
      await screen.findByRole("radio", { name: "Just me" }),
    ).toBeInTheDocument();
  });

  it("guestsSeeTheHouseholdWithNoSwitchAndNoSave", async () => {
    const { fetch } = renderAt("/reports?scope=me", { role: "guest" });
    await loaded();
    await vi.waitFor(() =>
      expect(reportCalls(fetch).at(-1)).toContain("scope=household"),
    );
    await openFilters();

    expect(
      screen.queryByRole("radio", { name: "Just me" }),
    ).not.toBeInTheDocument();
    expect(
      screen.queryByRole("button", { name: "Save" }),
    ).not.toBeInTheDocument();
    expect(
      reportCalls(fetch).some((url) => url.includes("scope=me")),
      "a guest never asks for Just me",
    ).toBe(false);
  });
});

describe("ReportsPage transactions and summary", () => {
  const txCalls = (fetch: ReturnType<typeof vi.fn>) =>
    fetch.mock.calls
      .map(([url]) => String(url))
      .filter((url) => url.startsWith("/api/v1/reports/transactions?"));
  const summaryCalls = (fetch: ReturnType<typeof vi.fn>) =>
    fetch.mock.calls
      .map(([url]) => String(url))
      .filter((url) => url.startsWith("/api/v1/reports/transactions/summary?"));
  const foodGroupButton = () =>
    within(
      document.querySelector<HTMLElement>('section[data-section="spending"]')!,
    ).getByRole("button", {
      name: "Show the transactions for Food and dining",
    });

  it("cashFlowListsItsTransactionsAndSummary", async () => {
    const { fetch } = renderAt("/reports?period=month&at=2026-11");
    await loaded();

    expect(
      await screen.findByRole("heading", { name: "Transactions" }),
    ).toBeInTheDocument();
    const summary = screen.getByRole("region", { name: "Summary" });
    expect(summary).toBeInTheDocument();
    expect(
      await within(summary).findByText("Total income"),
    ).toBeInTheDocument();
    expect(within(summary).getByText("Total spending")).toBeInTheDocument();
    await vi.waitFor(() => {
      expect(txCalls(fetch).at(-1)).toContain("flow=cash_flow");
      expect(txCalls(fetch).at(-1)).toContain("range=month%3A2026-11");
      expect(summaryCalls(fetch).at(-1)).toContain("flow=cash_flow");
      expect(summaryCalls(fetch).at(-1)).toContain("range=month%3A2026-11");
    });
  });

  it("netWorthAndCompareHaveNoList", async () => {
    const { fetch } = renderAt("/reports?tab=net_worth");
    await screen.findByRole("heading", { name: "Net worth" });
    expect(
      screen.queryByRole("heading", { name: "Transactions" }),
    ).not.toBeInTheDocument();
    expect(
      screen.queryByRole("region", { name: "Summary" }),
    ).not.toBeInTheDocument();
    expect(txCalls(fetch)).toHaveLength(0);
    expect(summaryCalls(fetch)).toHaveLength(0);

    await userEvent.click(screen.getByRole("tab", { name: "Compare" }));
    await screen.findByRole("heading", { name: "How you compare" });
    expect(
      screen.queryByRole("heading", { name: "Transactions" }),
    ).not.toBeInTheDocument();
    expect(
      screen.queryByRole("region", { name: "Summary" }),
    ).not.toBeInTheDocument();
    expect(txCalls(fetch)).toHaveLength(0);
    expect(summaryCalls(fetch)).toHaveLength(0);
  });

  it("clickingAGroupNarrowsTheListAndShowsAChip", async () => {
    const { fetch } = renderAt(
      "/reports?tab=spending&period=month&at=2026-11",
      {
        foodName: "Food and dining",
      },
    );
    await screen.findByRole("heading", { name: "Spending" });
    await userEvent.click(spendingRadio("Table"));
    await userEvent.click(
      await screen.findByRole("button", {
        name: "Show the transactions for Food and dining",
      }),
    );

    expect(screen.queryByRole("dialog")).not.toBeInTheDocument();
    expect(
      screen.getByRole("button", { name: "Remove Food and dining" }),
    ).toBeInTheDocument();
    expect(
      within(screen.getByRole("region", { name: "Summary" })).getByText(
        "Food and dining",
      ),
    ).toBeInTheDocument();
    expect(
      await within(screen.getByRole("region", { name: "Summary" })).findByText(
        "Total spending",
      ),
    ).toBeInTheDocument();
    expect(
      within(screen.getByRole("region", { name: "Summary" })).queryByText(
        "Total income",
      ),
    ).not.toBeInTheDocument();
    expect(document.activeElement).toBe(
      screen.getByRole("heading", { name: "Transactions" }),
    );
    await vi.waitFor(() => {
      expect(txCalls(fetch).at(-1)).toContain("groupKey=food");
      expect(txCalls(fetch).at(-1)).toContain("flow=spending");
      expect(summaryCalls(fetch).at(-1)).toContain("groupKey=food");
      expect(summaryCalls(fetch).at(-1)).toContain("flow=spending");
    });
  });

  it("removingTheChipWidensTheList", async () => {
    const { fetch } = renderAt(
      "/reports?tab=spending&period=month&at=2026-11",
      {
        foodName: "Food and dining",
      },
    );
    await screen.findByRole("heading", { name: "Spending" });
    await userEvent.click(spendingRadio("Table"));
    await userEvent.click(foodGroupButton());
    await userEvent.click(
      screen.getByRole("button", { name: "Remove Food and dining" }),
    );

    expect(
      screen.queryByRole("button", { name: "Remove Food and dining" }),
    ).not.toBeInTheDocument();
    expect(
      within(screen.getByRole("region", { name: "Summary" })).queryByText(
        "Food and dining",
      ),
    ).not.toBeInTheDocument();
    expect(document.activeElement).toBe(
      screen.getByRole("heading", { name: "Transactions" }),
    );
    await vi.waitFor(() => {
      expect(txCalls(fetch).at(-1)).toContain("flow=spending");
      expect(txCalls(fetch).at(-1)).not.toContain("groupKey=food");
      expect(summaryCalls(fetch).at(-1)).toContain("flow=spending");
      expect(summaryCalls(fetch).at(-1)).not.toContain("groupKey=food");
    });
  });

  it("changingThePeriodOrTabClearsTheNarrowing", async () => {
    renderAt("/reports?tab=spending&period=month&at=2026-11", {
      foodName: "Food and dining",
    });
    await screen.findByRole("heading", { name: "Spending" });
    await userEvent.click(spendingRadio("Table"));
    await userEvent.click(foodGroupButton());
    expect(
      screen.getByRole("button", { name: "Remove Food and dining" }),
    ).toBeInTheDocument();

    // Changing period clears it.
    await userEvent.click(
      screen.getByRole("button", { name: "Previous month" }),
    );
    expect(
      screen.queryByRole("button", { name: "Remove Food and dining" }),
    ).not.toBeInTheDocument();

    // Narrow again, then switch tab.
    await userEvent.click(foodGroupButton());
    expect(
      screen.getByRole("button", { name: "Remove Food and dining" }),
    ).toBeInTheDocument();
    await userEvent.click(screen.getByRole("tab", { name: "Cash flow" }));
    expect(
      screen.queryByRole("button", { name: "Remove Food and dining" }),
    ).not.toBeInTheDocument();
    // Returning to Spending must not bring the cleared narrowing back.
    await userEvent.click(screen.getByRole("tab", { name: "Spending" }));
    expect(
      screen.queryByRole("button", { name: "Remove Food and dining" }),
    ).not.toBeInTheDocument();
    await userEvent.click(screen.getByRole("tab", { name: "Cash flow" }));

    // Narrow on Cash flow via the table, then change a filter.
    await userEvent.click(viewRadio("income-spending", "Table"));
    await userEvent.click(
      screen.getByRole("button", {
        name: "Show the transactions for Income, November 2026",
      }),
    );
    expect(
      screen.getByRole("button", { name: /^Remove Income/ }),
    ).toBeInTheDocument();
    await openFilters();
    await userEvent.click(screen.getByRole("button", { name: /^Accounts/ }));
    await userEvent.click(screen.getByRole("checkbox", { name: /Checking/ }));
    await vi.waitFor(() =>
      expect(
        screen.queryByRole("button", { name: /^Remove Income/ }),
      ).not.toBeInTheDocument(),
    );
  });

  it("aRefusedPeriodAsksForNoTransactions", async () => {
    const { fetch } = renderAt("/reports?from=2026-03-05&to=2026-03-01", {
      reportError: new Response(
        JSON.stringify({
          status: 400,
          error: "validation_failed",
          detail: "Some fields aren't valid.",
          errors: [{ field: "range", message: "Start must be before end." }],
        }),
        {
          status: 400,
          headers: { "Content-Type": "application/problem+json" },
        },
      ),
    });

    await screen.findByText("Start must be before end.");
    expect(txCalls(fetch)).toHaveLength(0);
    expect(summaryCalls(fetch)).toHaveLength(0);
  });

  it("narrowingCashFlowToIncomeHidesTotalSpendingUntilCleared", async () => {
    renderAt("/reports?period=month&at=2026-11");
    await loaded();

    const summary = screen.getByRole("region", { name: "Summary" });
    expect(
      await within(summary).findByText("Total income"),
    ).toBeInTheDocument();
    expect(within(summary).getByText("Total spending")).toBeInTheDocument();

    await userEvent.click(viewRadio("income-spending", "Table"));
    await userEvent.click(
      screen.getByRole("button", {
        name: "Show the transactions for Income, November 2026",
      }),
    );

    expect(within(summary).getByText("Total income")).toBeInTheDocument();
    expect(
      within(summary).queryByText("Total spending"),
    ).not.toBeInTheDocument();

    await userEvent.click(
      screen.getByRole("button", { name: /^Remove Income/ }),
    );
    expect(
      await within(summary).findByText("Total spending"),
    ).toBeInTheDocument();
  });
});

describe("ReportsPage income", () => {
  const tab = (name: string) => screen.getByRole("tab", { name });
  const incomeSection = () =>
    document.querySelector<HTMLElement>('section[data-section="income"]')!;
  const incomeRadio = (name: string) =>
    within(incomeSection()).getByRole("radio", { name });
  const incomeOf = (setup: { sections: { key: string }[] }) =>
    setup.sections.find((s) => s.key === "income");
  const lastCall = (
    fetch: ReturnType<typeof vi.fn>,
    prefix:
      "/api/v1/reports/transactions?" | "/api/v1/reports/transactions/summary?",
  ) =>
    fetch.mock.calls
      .map(([url]) => String(url))
      .filter((url) => url.startsWith(prefix))
      .at(-1) ?? "";
  const bothAsk = async (
    fetch: ReturnType<typeof vi.fn>,
    has: string[],
    hasNot: string[] = [],
  ) =>
    vi.waitFor(() => {
      for (const prefix of [
        "/api/v1/reports/transactions?",
        "/api/v1/reports/transactions/summary?",
      ] as const) {
        const url = lastCall(fetch, prefix);
        for (const part of has) expect(url, prefix).toContain(part);
        for (const part of hasNot) expect(url, prefix).not.toContain(part);
      }
    });
  const openIncome = async (
    path = "/reports?tab=income&period=month&at=2026-11",
  ) => {
    const rendered = renderAt(path);
    await screen.findByRole("heading", { name: "Income" });
    return rendered;
  };

  it("theTabsKeepTheirOrder", async () => {
    renderAt("/reports");
    await loaded();
    expect(screen.getAllByRole("tab").map((t) => t.textContent)).toEqual([
      "Cash flow",
      "Spending",
      "Income",
      "Net worth",
      "Compare",
    ]);
  });

  it("theIncomeTabListsIncomeTransactionsAndSummary", async () => {
    const { fetch } = await openIncome();
    expect(tab("Income")).toHaveAttribute("aria-selected", "true");
    expect(order()).toEqual(["income"]);
    expect(
      await screen.findByRole("heading", { name: "Transactions" }),
    ).toBeInTheDocument();
    const summary = screen.getByRole("region", { name: "Summary" });
    expect(summary).toBeInTheDocument();
    expect(
      await within(summary).findByText("Total income"),
    ).toBeInTheDocument();
    expect(
      within(summary).queryByText("Total spending"),
    ).not.toBeInTheDocument();
    await bothAsk(fetch, ["flow=income", "range=month%3A2026-11"]);
  });

  it("aCategoryNarrowsBothWithAChip", async () => {
    const { fetch } = await openIncome();
    await userEvent.click(incomeRadio("Table"));
    await userEvent.click(
      within(incomeSection()).getByRole("button", {
        name: "Show the transactions for Paycheck",
      }),
    );

    expect(
      screen.getByRole("button", { name: "Remove Paycheck" }),
    ).toBeInTheDocument();
    await bothAsk(fetch, ["flow=income", "categoryKey=income.paycheck"]);

    await userEvent.click(
      screen.getByRole("button", { name: "Remove Paycheck" }),
    );
    await bothAsk(fetch, ["flow=income"], ["categoryKey=income.paycheck"]);
  });

  it("aPayerAndNoPayerNarrowBothWithAChip", async () => {
    const { fetch, search } = await openIncome();
    await userEvent.click(incomeRadio("Table"));
    await userEvent.click(incomeRadio("By payer"));
    expect(search().get("incomeBy")).toBe("payer");

    await userEvent.click(
      within(incomeSection()).getByRole("button", {
        name: "Show the transactions for Acme Corp",
      }),
    );
    expect(
      screen.getByRole("button", { name: "Remove Acme Corp" }),
    ).toBeInTheDocument();
    await bothAsk(fetch, ["flow=income", "merchantKey=acme"], ["noMerchant"]);

    await userEvent.click(
      within(incomeSection()).getByRole("button", {
        name: "Show the transactions for No payer",
      }),
    );
    expect(
      screen.getByRole("button", { name: "Remove No payer" }),
    ).toBeInTheDocument();
    await bothAsk(fetch, ["flow=income", "noMerchant=true"], ["merchantKey"]);
  });

  it("theUrlsViewAndSplitBeatTheLayoutAndAreSaved", async () => {
    const layout = defaultSections.map((s) =>
      s.key === "income"
        ? { ...s, view: "donut", cardViews: { by: "category" } }
        : s,
    );
    const { calls } = renderAt(
      "/reports?tab=income&incomeView=table&incomeBy=payer",
      { layout },
    );
    await screen.findByRole("heading", { name: "Income" });
    expect(incomeRadio("Table")).toBeChecked();
    expect(incomeRadio("By payer")).toBeChecked();

    await userEvent.click(screen.getByRole("button", { name: "Save" }));
    await userEvent.type(
      screen.getByRole("textbox", { name: "Name" }),
      "Paydays{Enter}",
    );
    await vi.waitFor(() => expect(calls("POST")).toHaveLength(1));
    const setup = calls("POST")[0].body.setup;
    expect(incomeOf(setup)).toEqual({
      key: "income",
      hidden: false,
      view: "table",
      cardViews: { by: "payer" },
    });
    expect(setup.tab).toBe("income");
  });

  it("theLayoutsViewAndSplitShowWhenTheUrlHasNone", async () => {
    const layout = defaultSections.map((s) =>
      s.key === "income"
        ? { ...s, view: "donut", cardViews: { by: "payer" } }
        : s,
    );
    renderAt("/reports?tab=income", { layout });
    await screen.findByRole("heading", { name: "Income" });
    expect(incomeRadio("Donut")).toBeChecked();
    expect(incomeRadio("By payer")).toBeChecked();
  });

  it("changingTheViewAndSplitIsKeptInTheUrlAndYourLayout", async () => {
    const { puts, search } = renderAt("/reports?tab=income");
    await screen.findByRole("heading", { name: "Income" });

    await userEvent.click(incomeRadio("Donut"));
    await userEvent.click(incomeRadio("By payer"));

    expect(search().get("incomeView")).toBe("donut");
    expect(search().get("incomeBy")).toBe("payer");
    await vi.waitFor(
      () =>
        expect(incomeOf(puts().at(-1)?.setup ?? { sections: [] })).toEqual({
          key: "income",
          hidden: false,
          view: "donut",
          cardViews: { by: "payer" },
        }),
      { timeout: 3000 },
    );
  });

  it("openingASavedReportAppliesItsIncomeViewAndSplit", async () => {
    const { search } = renderAt("/reports?incomeView=donut", {
      saved: {
        r1: monthly({
          setup: {
            sections: defaultSections.map((s) =>
              s.key === "income"
                ? { ...s, view: "table", cardViews: { by: "payer" } }
                : s,
            ),
            period: relativeMonth,
            tab: "income",
          },
        }),
      },
    });
    await loaded();
    await userEvent.click(savedMenu());
    await userEvent.click(
      await within(
        screen.getByRole("menu", { name: "Saved reports" }),
      ).findByRole("menuitemradio", { name: "Monthly check-in" }),
    );

    await vi.waitFor(() => expect(search().get("report")).toBe("r1"));
    expect(search().get("incomeView")).toBe("table");
    expect(search().get("incomeBy")).toBe("payer");
    expect(search().get("tab")).toBe("income");
    await screen.findByRole("heading", { name: "Income" });
    expect(incomeRadio("Table")).toBeChecked();
    expect(incomeRadio("By payer")).toBeChecked();
    expect(screen.queryByText("Unsaved changes")).not.toBeInTheDocument();
  });

  it("comparesIncomeAfterTaxRowOpensTheIncomeTab", async () => {
    Element.prototype.scrollIntoView = vi.fn();
    renderAt("/reports?tab=compare", { peers: fullPeers() });
    await userEvent.click(
      await screen.findByRole("button", { name: /^Income after tax/ }),
    );
    await userEvent.click(screen.getByRole("link", { name: "See Income →" }));

    expect(tab("Income")).toHaveAttribute("aria-selected", "true");
    expect(
      await screen.findByRole("heading", { name: "Income" }),
    ).toBeInTheDocument();
  });

  it("incomeAfterTaxIsOnIncomeAndSavedLastYearStaysOnCashFlow", async () => {
    renderAt("/reports?tab=income", { peers: fullPeers() });
    await screen.findByRole("heading", { name: "Income" });
    expect(
      await within(incomeSection()).findByText("Income after tax"),
    ).toBeInTheDocument();
    expect(screen.queryByText("Saved last year")).not.toBeInTheDocument();

    await userEvent.click(tab("Cash flow"));
    const incomeSpending = await screen.findByRole("heading", {
      name: "Income and spending",
    });
    expect(
      await within(incomeSpending.closest("section")!).findByText(
        "Saved last year",
      ),
    ).toBeInTheDocument();
    expect(screen.queryByText("Income after tax")).not.toBeInTheDocument();
  });
});

describe("ReportsPage cards", () => {
  /** Region and heading names in page order, for the cards named. */
  const orderOf = (...names: string[]) =>
    screen
      .getAllByRole("heading")
      .map((h) => h.textContent ?? "")
      .filter((name) => names.includes(name));
  const customize = async () => {
    await userEvent.click(
      await screen.findByRole("button", { name: "Customize" }),
    );
    return screen.getByRole("dialog", { name: /^Customize / });
  };
  const done = () =>
    userEvent.click(screen.getByRole("button", { name: "Done" }));
  const toggle = (name: string) =>
    userEvent.click(screen.getByRole("switch", { name: `Show ${name}` }));
  const cardCalls = (fetch: ReturnType<typeof renderAt>["fetch"]) =>
    fetch.mock.calls
      .filter(
        ([url, init]) =>
          url.startsWith("/api/v1/card-layouts") && init?.method !== "GET",
      )
      .map(([url, init]) => ({
        method: init?.method,
        url,
        body: init?.body ? JSON.parse(String(init.body)) : undefined,
      }));
  /** Longer than the pause before a layout is saved. */
  const pastTheSaveDelay = () => new Promise((r) => setTimeout(r, 650));
  const tabNamed = (name: string) => screen.getByRole("tab", { name });
  const SPENDING = [
    "Where it went",
    "Top merchants",
    "Spending pace",
    "Compared with households like yours",
  ];

  it("cashFlowFollowsYourOrderAndSkipsHiddenCards", async () => {
    renderAt("/reports?tab=cash_flow", {
      cardLayouts: [yours("cash_flow", "income_spending", "cash_flow")],
    });
    await loaded();
    expect(order()).toEqual(["income-spending", "cash-flow"]);

    await customize();
    await toggle("Where your money went");
    await done();
    expect(order()).toEqual(["income-spending"]);
    // Transactions and Summary aren't cards: they stay.
    expect(
      screen.getByRole("heading", { name: "Transactions" }),
    ).toBeInTheDocument();
  });

  it("spendingFollowsYourOrderAndSkipsHiddenCards", async () => {
    renderAt("/reports?tab=spending", {
      peers: fullPeers(),
      cardLayouts: [
        yours("spending", "compared", "pace", "-merchants", "where_it_went"),
      ],
    });
    await screen.findByRole("heading", { name: SPENDING[3] });

    expect(orderOf(...SPENDING)).toEqual([
      SPENDING[3],
      SPENDING[2],
      SPENDING[0],
    ]);
  });

  it("netWorthFollowsYourOrderAndSkipsHiddenCards", async () => {
    renderAt("/reports?tab=net_worth", {
      peers: fullPeers(),
      cardLayouts: [yours("net_worth", "debt", "-assets", "net_worth")],
    });
    await screen.findByRole("heading", { name: "Net worth" });

    expect(orderOf("Net worth", "Assets", "Debt")).toEqual([
      "Debt",
      "Net worth",
    ]);
  });

  it("compareMixesTheRankAndTheComparisonsInYourOrder", async () => {
    renderAt("/reports?tab=compare", {
      peers: fullPeers(),
      cardLayouts: [
        yours("compare", "debt", "rank", "-income_spending", "wealth"),
      ],
    });
    await screen.findByRole("region", { name: "Wealth" });

    const page = screen.getByRole("region", { name: "How you compare" });
    const text = page.textContent ?? "";
    const places = [
      text.indexOf("Total debt"),
      text.indexOf("Your rank"),
      text.indexOf("Net worth"),
    ];
    expect(places.every((p) => p >= 0)).toBe(true);
    expect(places).toEqual([...places].sort((a, b) => a - b));
    expect(
      within(page).queryByRole("region", { name: "Income & spending" }),
    ).not.toBeInTheDocument();
    // The surveys stay at the bottom.
    expect(text).toContain("Survey of Consumer Finances");
  });

  it("aFailedLoadShowsTheDefaultCards", async () => {
    renderAt("/reports", { cardsStatus: 500 });
    await loaded();
    expect(order()).toEqual(["cash-flow", "income-spending"]);
  });

  it.each([
    ["cash_flow", defaultCards.cash_flow],
    ["spending", defaultCards.spending],
    ["net_worth", defaultCards.net_worth],
    ["compare", defaultCards.compare],
  ])("allHiddenOn %s saysSoAndOffersCustomize", async (key, all) => {
    renderAt(`/reports?tab=${key}`, {
      peers: fullPeers(),
      cardLayouts: [yours(key, ...all.map((c) => `-${c.key}`))],
    });

    const message = await screen.findByText("All cards on this tab are hidden");
    expect(order()).toEqual([]);
    expect(
      screen.queryByRole("link", { name: /as CSV/ }),
    ).not.toBeInTheDocument();
    await userEvent.click(
      within(message.parentElement!).getByRole("button", { name: "Customize" }),
    );
    expect(
      screen.getByRole("dialog", { name: /^Customize / }),
    ).toBeInTheDocument();
  });

  it("incomeHasNoCustomize", async () => {
    renderAt("/reports?tab=income");
    await screen.findByRole("heading", { name: "Income" });
    await screen.findByRole("button", { name: "Save" });
    expect(
      screen.queryByRole("button", { name: "Customize" }),
    ).not.toBeInTheDocument();
    await userEvent.click(tabNamed("Spending"));
    expect(
      await screen.findByRole("button", { name: "Customize" }),
    ).toBeInTheDocument();
  });

  it("aGuestHasNoCustomizeAndNoShow", async () => {
    renderAt("/reports?tab=net_worth#report-section-debt", {
      role: "guest",
      cardLayouts: [yours("net_worth", "net_worth", "assets", "-debt")],
    });
    await screen.findByText("Debt is hidden on this tab");
    expect(
      screen.queryByRole("button", { name: "Show" }),
    ).not.toBeInTheDocument();
    expect(
      screen.queryByRole("button", { name: "Customize" }),
    ).not.toBeInTheDocument();
  });

  it("aFailedCardSaveShowsRetryWhenClosedAndHidesBehindASavedReport", async () => {
    const { fetch } = renderAt("/reports?tab=cash_flow", {
      saved: { r1: monthly() },
    });
    await loaded();
    const answer = fetch.getMockImplementation()!;
    fetch.mockImplementation(async (url, init) =>
      url.startsWith("/api/v1/card-layouts") && init?.method === "PUT"
        ? Response.json({}, { status: 500 })
        : answer(url, init),
    );

    await customize();
    await toggle("Where your money went");
    await done();

    await screen.findByText("Your layout couldn't be saved.");
    expect(screen.getByRole("button", { name: "Retry" })).toBeInTheDocument();

    // Opening a saved report hides the personal-layout failure both on the page and in Customize.
    await userEvent.click(savedMenu());
    await userEvent.click(
      await within(
        screen.getByRole("menu", { name: "Saved reports" }),
      ).findByRole("menuitemradio", { name: "Monthly check-in" }),
    );
    await screen.findByText("Monthly check-in");
    expect(
      screen.queryByText("Your layout couldn't be saved."),
    ).not.toBeInTheDocument();
    await customize();
    expect(
      screen.queryByText("Your layout couldn't be saved."),
    ).not.toBeInTheDocument();
    await done();

    // Returning to personal layout surfaces Retry again and clicking it resends the PUT.
    await userEvent.click(savedMenu());
    await userEvent.click(
      await within(
        screen.getByRole("menu", { name: "Saved reports" }),
      ).findByRole("menuitemradio", { name: /your layout/i }),
    );
    await screen.findByText("Your layout couldn't be saved.");
    fetch.mockImplementation(answer);
    await userEvent.click(screen.getByRole("button", { name: "Retry" }));
    await vi.waitFor(() =>
      expect(
        screen.queryByText("Your layout couldn't be saved."),
      ).not.toBeInTheDocument(),
    );
    expect(cardCalls(fetch)).toHaveLength(2);
  });

  it("yourChangesAreSavedPerTab", async () => {
    const { fetch } = renderAt("/reports?tab=spending");
    const panel = await customize();
    expect(panel).toHaveAccessibleName("Customize Spending");
    await userEvent.click(
      screen.getByRole("button", { name: "Move Top merchants up" }),
    );
    await toggle("Spending pace");
    await done();
    // Leaving the tab sends what was waiting, to the tab it was made on.
    await userEvent.click(tabNamed("Net worth"));

    await vi.waitFor(() => expect(cardCalls(fetch)).toHaveLength(1));
    expect(cardCalls(fetch)[0]).toEqual({
      method: "PUT",
      url: "/api/v1/card-layouts/reports.spending/web",
      body: {
        cards: cards("merchants", "where_it_went", "-pace", "compared"),
      },
    });
    await userEvent.click(tabNamed("Spending"));
    expect(orderOf(...SPENDING)).toEqual([SPENDING[1], SPENDING[0]]);
  });

  describe("with a saved report open", () => {
    it("aReportWithoutCardsShowsYourLayoutAndIsUnchanged", async () => {
      renderAt("/reports?report=r1", {
        saved: { r1: monthly() },
        cardLayouts: [yours("cash_flow", "-cash_flow", "income_spending")],
      });
      await screen.findByText("Monthly check-in");
      await loaded();

      expect(order()).toEqual(["income-spending"]);
      expect(screen.queryByText("Unsaved changes")).not.toBeInTheDocument();
    });

    it("customizingChangesOnlyTheReportAndUpdateSavesEveryTab", async () => {
      const { fetch, calls } = renderAt("/reports?report=r1", {
        saved: { r1: monthly() },
        cardLayouts: [yours("spending", "pace", "-merchants")],
      });
      await screen.findByText("Monthly check-in");
      await loaded();

      await customize();
      await toggle("Where your money went");
      await done();
      expect(order()).toEqual(["income-spending"]);
      expect(screen.getByText("Unsaved changes")).toBeInTheDocument();

      await userEvent.click(screen.getByRole("button", { name: "Update" }));
      await vi.waitFor(() =>
        expect(screen.queryByText("Unsaved changes")).not.toBeInTheDocument(),
      );
      expect(
        calls("PUT", "/api/v1/reports/saved/r1")[0].body.setup.cards,
      ).toEqual({
        ...defaultCards,
        cash_flow: cards("-cash_flow", "income_spending"),
        spending: cards("where_it_went", "pace", "-merchants", "compared"),
      });
      await pastTheSaveDelay();
      expect(cardCalls(fetch)).toEqual([]);
    });

    it("itsOwnCardsWinOverYourLayout", async () => {
      renderAt("/reports?report=r1&tab=net_worth", {
        saved: {
          r1: monthly({
            setup: {
              sections: defaultSections,
              period: relativeMonth,
              cards: { net_worth: cards("debt", "net_worth", "-assets") },
            },
          }),
        },
        peers: fullPeers(),
        cardLayouts: [yours("net_worth", "-debt", "net_worth", "assets")],
      });
      await screen.findByText("Monthly check-in");
      await screen.findByRole("heading", { name: "Net worth" });

      expect(orderOf("Net worth", "Assets", "Debt")).toEqual([
        "Debt",
        "Net worth",
      ]);
      expect(screen.queryByText("Unsaved changes")).not.toBeInTheDocument();
    });

    it("resetChangesTheReportAndNeverYourLayout", async () => {
      const { fetch } = renderAt("/reports?report=r1", {
        saved: {
          r1: monthly({
            setup: {
              sections: defaultSections,
              period: relativeMonth,
              cards: { cash_flow: cards("income_spending", "-cash_flow") },
            },
          }),
        },
        cardLayouts: [yours("cash_flow", "-income_spending", "cash_flow")],
      });
      await screen.findByText("Monthly check-in");
      await loaded();
      expect(order()).toEqual(["income-spending"]);

      await customize();
      await userEvent.click(
        screen.getByRole("button", { name: "Reset layout" }),
      );
      await done();

      expect(order()).toEqual(["cash-flow", "income-spending"]);
      expect(screen.getByText("Unsaved changes")).toBeInTheDocument();
      await pastTheSaveDelay();
      expect(cardCalls(fetch)).toEqual([]);
    });
  });

  describe("links to a hidden card", () => {
    const debtHidden = yours("net_worth", "net_worth", "assets", "-debt");

    it("aBookmarkSaysTheCardIsHiddenAndShowBringsItBack", async () => {
      const { fetch } = renderAt("/reports#report-section-debt", {
        peers: fullPeers(),
        cardLayouts: [debtHidden],
      });
      const line = await screen.findByText("Debt is hidden on this tab");
      expect(tabNamed("Net worth")).toHaveAttribute("aria-selected", "true");
      expect(line.parentElement).toHaveFocus();
      expect(orderOf("Debt")).toEqual([]);
      expect(cardCalls(fetch), "nothing changes until Show").toEqual([]);

      await userEvent.click(
        await screen.findByRole("button", { name: "Show" }),
      );

      expect(line).not.toBeInTheDocument();
      expect(orderOf("Debt")).toEqual(["Debt"]);
      expect(document.activeElement?.id).toBe("report-section-debt");
      await vi.waitFor(() =>
        expect(cardCalls(fetch).map((c) => c.body)).toEqual([
          { cards: cards("net_worth", "assets", "debt") },
        ]),
      );

      // The link is done with: hiding the card again doesn't bring the line back.
      await customize();
      await toggle("Debt");
      expect(
        screen.queryByText("Debt is hidden on this tab"),
      ).not.toBeInTheDocument();
    });

    it("aCompareLinkSaysSoAndLeavingTheTabClearsIt", async () => {
      renderAt("/reports?tab=compare", {
        peers: fullPeers(),
        cardLayouts: [debtHidden],
      });
      await userEvent.click(
        await screen.findByRole("button", { name: /^Total debt, / }),
      );
      await userEvent.click(screen.getByRole("link", { name: "See Debt →" }));

      const line = await screen.findByText("Debt is hidden on this tab");
      expect(tabNamed("Net worth")).toHaveAttribute("aria-selected", "true");
      expect(line.parentElement).toHaveFocus();

      await userEvent.click(tabNamed("Cash flow"));
      await userEvent.click(tabNamed("Net worth"));
      expect(
        screen.queryByText("Debt is hidden on this tab"),
      ).not.toBeInTheDocument();
    });

    it("showInASavedReportMarksItChanged", async () => {
      const { fetch } = renderAt(
        "/reports?report=r1&tab=net_worth#report-section-debt",
        {
          saved: {
            r1: monthly({
              setup: {
                sections: defaultSections,
                period: relativeMonth,
                cards: { net_worth: debtHidden.cards },
              },
            }),
          },
          peers: fullPeers(),
        },
      );
      await screen.findByText("Debt is hidden on this tab");
      expect(screen.queryByText("Unsaved changes")).not.toBeInTheDocument();

      await userEvent.click(
        await screen.findByRole("button", { name: "Show" }),
      );

      expect(orderOf("Debt")).toEqual(["Debt"]);
      expect(screen.getByText("Unsaved changes")).toBeInTheDocument();
      await pastTheSaveDelay();
      expect(cardCalls(fetch)).toEqual([]);
    });

    it("homesCompareLinkOffersTheComparisonsBack", async () => {
      renderAt("/reports?tab=compare#report-section-compare", {
        peers: fullPeers(),
        cardLayouts: [
          yours("compare", "rank", "-wealth", "-income_spending", "-debt"),
        ],
      });
      await screen.findByText("Wealth is hidden on this tab");
      await userEvent.click(
        await screen.findByRole("button", { name: "Show" }),
      );
      expect(screen.getByRole("region", { name: "Wealth" })).toBeVisible();
      expect(document.activeElement?.id).toBe("report-card-wealth");
    });

    it("aSpendingLinkIsAboutWhereItWent", async () => {
      renderAt("/reports#report-section-spending", {
        cardLayouts: [yours("spending", "-where_it_went")],
      });
      await screen.findByText("Where it went is hidden on this tab");
      await userEvent.click(
        await screen.findByRole("button", { name: "Show" }),
      );
      expect(document.activeElement?.id).toBe("report-card-where_it_went");
    });
  });
});
