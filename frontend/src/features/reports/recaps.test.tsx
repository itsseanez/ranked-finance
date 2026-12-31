import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { render, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { createMemoryRouter, RouterProvider } from "react-router";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { MonthlyRecapPage } from "@/features/reports/MonthlyRecapPage";
import { RecapsListPage } from "@/features/reports/RecapsListPage";
import { YearlyRecapPage } from "@/features/reports/YearlyRecapPage";

class NoResize {
  observe() {}
  unobserve() {}
  disconnect() {}
}

const list = {
  today: "2026-12-30",
  years: [
    { year: 2026, yearToDate: true },
    { year: 2025, yearToDate: false },
  ],
  months: ["2026-11", "2026-10", "2025-12"],
};
const compared = {
  income: "5000.00",
  spending: "3200.00",
  saved: "1800.00",
  savingsRate: 36,
  incomeChange: "0.00",
  spendingChange: "-200.00",
  savedChange: "200.00",
  savingsRateChange: 4,
};
const monthly = {
  month: "2026-11",
  from: "2026-11-01",
  to: "2026-11-30",
  today: "2026-12-30",
  currency: "USD",
  previousMonth: "2026-10",
  nextMonth: null as string | null,
  rank: {
    held: "gold",
    changes: [{ date: "2026-11-12", rank: "gold", kind: "earned" }] as {
      date: string;
      rank: string | null;
      kind: string;
    }[],
  },
  summary: {
    income: "5000.00",
    spending: "3000.00",
    saved: "2000.00",
    invested: "500.00",
    savingsRate: 40 as number | null,
    previous: compared as typeof compared | null,
    average: {
      ...compared,
      months: 12,
      spendingChange: "100.25",
      savingsRateChange: -1,
    } as (typeof compared & { months: number }) | null,
  },
  netWorth: {
    startDate: "2026-11-01",
    endDate: "2026-11-30",
    startTotal: "9000.00",
    endTotal: "10500.00",
    changeTotal: "1500.00",
    groups: [
      { group: "cash", start: "10000.00", end: "11000.00", change: "1000.00" },
      {
        group: "credit_cards",
        start: "-1000.00",
        end: "-500.00",
        change: "500.00",
      },
    ],
  } as object | null,
  averageMonths: 12,
  topCategories: [
    {
      key: "food.groceries",
      groupKey: "food",
      amount: "800.00",
      previous: "700.00",
      monthlyAverage: "750.00",
      changeFromAverage: "50.00",
    },
  ],
  biggestChanges: [
    {
      key: "food.groceries",
      groupKey: "food",
      amount: "800.00",
      monthlyAverage: "750.00",
      change: "50.00",
      percentChange: 7,
    },
  ],
  largestTransactions: [
    {
      id: "t1",
      date: "2026-11-05",
      merchant: "Corner Market",
      amount: "-210.40",
      currency: "USD",
      categoryKey: "food.groceries",
      tags: [{ id: "g1", name: "Trip", color: "sky" }],
    },
  ],
  tags: [
    { id: "g1", name: "Trip", color: "sky", spending: "210.40", count: 1 },
  ],
};
const month = (key: string, rate: number, extra = {}) => ({
  month: key,
  income: "5000.00",
  spending: "3000.00",
  saved: "2000.00",
  savingsRate: rate,
  complete: true,
  hasRecap: true,
  ...extra,
});
const yearly = {
  year: 2026,
  yearToDate: true,
  from: "2026-01-01",
  to: "2026-12-30",
  today: "2026-12-30",
  currency: "USD",
  previousFrom: "2025-01-01" as string | null,
  previousTo: "2025-12-30",
  previousYear: 2025,
  nextYear: null,
  rankAtStart: "silver" as string | null,
  rank: monthly.rank,
  summary: { ...monthly.summary, average: null },
  netWorth: monthly.netWorth,
  legend: {
    start: {
      date: "2026-01-01",
      assets: "400000.00",
      yearlySpending: "40000.00",
      yearsCovered: "10.00",
    },
    end: {
      date: "2026-12-30",
      assets: "460000.00",
      yearlySpending: "40000.00",
      yearsCovered: "11.50",
    },
    yearsChange: "1.50",
    targetYears: 25,
  } as object | null,
  groups: [
    {
      key: "food",
      amount: "9000.00",
      previous: "10000.00",
      change: "-1000.00",
      percentChange: -10,
      share: 100,
    },
  ],
  months: [
    month("2026-10", 42),
    month("2026-11", 12),
    month("2026-12", 30, { complete: false, hasRecap: false }),
  ],
  bestMonth: "2026-10",
  worstMonth: "2026-11",
  tags: monthly.tags,
};
const goldShare = {
  usOnly: false,
  rankShares: {
    group: { ageBand: "35-44", householdType: "couple", unit: "household" },
    shares: [{ rank: "gold", share: "0.20000" }],
  },
};

function renderAt(
  path: string,
  {
    body = {} as object,
    status = 200,
    role = "member",
    people = 2,
    peers = goldShare as object,
  } = {},
) {
  const urls: string[] = [];
  vi.stubGlobal(
    "fetch",
    vi.fn(async (url: string) => {
      urls.push(url);
      if (url === "/api/v1/me") return Response.json({ id: "u1", role });
      if (url === "/api/v1/household")
        return Response.json({ people: Array.from({ length: people }) });
      if (url.startsWith("/api/v1/reports/recaps"))
        return Response.json(body, { status });
      if (url === "/api/v1/peers") return Response.json(peers);
      if (url === "/api/v1/ranks")
        return Response.json({
          rank: "platinum",
          currency: "USD",
          ladder: [
            { key: "silver", name: "Silver" },
            { key: "gold", name: "Gold", params: { spendingMonths: "3" } },
          ],
        });
      if (url === "/api/v1/categories")
        return Response.json([
          {
            key: "food",
            name: "Food",
            categories: [{ key: "food.groceries", name: "Groceries" }],
          },
        ]);
      return Response.json([]);
    }),
  );
  const router = createMemoryRouter(
    [
      { path: "/reports/recaps", element: <RecapsListPage /> },
      {
        path: "/reports/recaps/monthly/:month",
        element: <MonthlyRecapPage />,
      },
      { path: "/reports/recaps/yearly/:year", element: <YearlyRecapPage /> },
    ],
    { initialEntries: [path] },
  );
  render(
    <QueryClientProvider client={new QueryClient()}>
      <RouterProvider router={router} />
    </QueryClientProvider>,
  );
  return { urls };
}

const MONTH = "/reports/recaps/monthly/2026-11";
const YEAR = "/reports/recaps/yearly/2026";
const section = (name: string) => within(screen.getByRole("region", { name }));
const title = (name: string) =>
  screen.findByRole("heading", { level: 1, name });

beforeEach(() => {
  vi.stubGlobal("ResizeObserver", NoResize);
  localStorage.clear();
});
afterEach(() => vi.unstubAllGlobals());

describe("RecapsListPage", () => {
  it("listsYearsThenMonthsNewestFirst", async () => {
    renderAt("/reports/recaps", { body: list });
    await screen.findByRole("region", { name: "Yearly recaps" });
    const hrefs = (name: string) =>
      section(name)
        .getAllByRole("link")
        .map((link) => link.getAttribute("href"));
    expect(hrefs("Yearly recaps")).toEqual([
      "/reports/recaps/yearly/2026",
      "/reports/recaps/yearly/2025",
    ]);
    expect(hrefs("Monthly recaps")).toEqual([
      "/reports/recaps/monthly/2026-11",
      "/reports/recaps/monthly/2026-10",
      "/reports/recaps/monthly/2025-12",
    ]);
    expect(
      screen.getByRole("link", { name: "2026 Year to date" }),
    ).toBeInTheDocument();
    expect(screen.getByRole("link", { name: "Reports" })).toHaveAttribute(
      "href",
      "/reports",
    );
  });

  it("saysWhenThereAreNone", async () => {
    renderAt("/reports/recaps", { body: { years: [], months: [] } });
    expect(await screen.findByText(/^No recaps yet/)).toBeInTheDocument();
  });

  it("justMeAsksForYourOwnRecapsAndCarriesOver", async () => {
    const { urls } = renderAt("/reports/recaps", { body: list });
    await userEvent.click(
      await screen.findByRole("radio", { name: "Just me" }),
    );
    await vi.waitFor(() =>
      expect(urls).toContain("/api/v1/reports/recaps?scope=me"),
    );
    expect(screen.getByRole("link", { name: "2025" })).toHaveAttribute(
      "href",
      "/reports/recaps/yearly/2025?scope=me",
    );
  });
});

describe("MonthlyRecapPage", () => {
  it("comparesTheMonthInWords", async () => {
    renderAt(MONTH, { body: monthly });
    await title("November 2026 recap");
    const summary = section("Income, spending, and savings");
    const tile = (label: string) =>
      summary.getByText(label, { selector: "dt" }).parentElement;
    expect(tile("Spending")).toHaveTextContent("$3,000.00");
    expect(tile("Spending")).toHaveTextContent(
      "$200.00 less than October 2026",
    );
    expect(tile("Spending")).toHaveTextContent(
      "$100.25 more than the 12-month average",
    );
    expect(tile("Income")).toHaveTextContent("Same as October 2026");
    expect(tile("Savings rate")).toHaveTextContent(
      "4 points higher than October 2026",
    );
    expect(tile("Savings rate")).toHaveTextContent(
      "1 point lower than the 12-month average",
    );
  });

  it("aFallingDebtReadsAsDebtPaidDown", async () => {
    renderAt(MONTH, { body: monthly });
    await title("November 2026 recap");
    const worth = section("Net worth");
    expect(worth.getByText("Up $1,500.00")).toBeInTheDocument();
    expect(worth.getByRole("row", { name: /^Credit cards/ })).toHaveTextContent(
      "Debt paid down $500",
    );
  });

  it("showsThePastRankWithItsRarityAndChanges", async () => {
    renderAt(MONTH, { body: monthly });
    await title("November 2026 recap");
    const rank = section("Rank");
    // The household holds Platinum today; the recap shows the rank it held then.
    expect(rank.getByText("Rank on Nov 30, 2026")).toBeInTheDocument();
    expect(await rank.findByText("Gold")).toBeInTheDocument();
    expect(rank.getByText("Earned Gold on Nov 12, 2026")).toBeInTheDocument();
    expect(await rank.findByText("1 in 5")).toBeInTheDocument();
  });

  it("aCanadianHouseholdSeesNoRarity", async () => {
    renderAt(MONTH, { body: monthly, peers: { ...goldShare, usOnly: true } });
    await title("November 2026 recap");
    expect(await section("Rank").findByText("Gold")).toBeInTheDocument();
    expect(section("Rank").queryByText("1 in 5")).not.toBeInTheDocument();
  });

  it("stepsExportsAndOpensInReports", async () => {
    renderAt(MONTH, { body: monthly });
    await title("November 2026 recap");
    const href = (name: string) =>
      screen.getByRole("link", { name }).getAttribute("href");
    expect(href("Previous recap, October 2026")).toBe(
      "/reports/recaps/monthly/2026-10",
    );
    expect(
      screen.queryByRole("link", { name: /^Next recap/ }),
    ).not.toBeInTheDocument();
    expect(href("Open in Reports")).toBe("/reports?period=month&at=2026-11");
    expect(href("Export the November 2026 recap as CSV")).toBe(
      "/api/v1/reports/recaps/monthly/2026-11.csv?scope=household",
    );
    expect(href("All recaps")).toBe("/reports/recaps");
  });

  it("listsTheLargestTransactionsWithTheirTags", async () => {
    renderAt(MONTH, { body: monthly });
    await title("November 2026 recap");
    const row = await section("Largest transactions").findByRole("row", {
      name: /^Corner Market/,
    });
    expect(
      within(row).getByRole("link", { name: "Open tag Trip" }),
    ).toHaveAttribute("href", "/reports/tags/g1");
    expect(row).toHaveTextContent("-$210.40");
    await vi.waitFor(() => expect(row).toHaveTextContent("Groceries"));
  });

  it("justMeSaysTheRankIsTheHouseholdsAndKeepsTheScope", async () => {
    const { urls } = renderAt(`${MONTH}?scope=me`, { body: monthly });
    await title("November 2026 recap");
    expect(urls).toContain("/api/v1/reports/recaps/monthly/2026-11?scope=me");
    expect(
      section("Rank").getByText(/^The rank is the whole household's/),
    ).toBeInTheDocument();
    expect(section("Tags").getByRole("link", { name: "Trip" })).toHaveAttribute(
      "href",
      "/reports/tags/g1?scope=me",
    );
  });

  it("aOnePersonHouseholdHidesTheSwitchAndHouseholdRankNote", async () => {
    const { urls } = renderAt(MONTH, { body: monthly, people: 1 });
    await title("November 2026 recap");
    expect(urls).toContain("/api/v1/reports/recaps/monthly/2026-11?scope=me");
    expect(
      screen.queryByRole("radio", { name: "Just me" }),
    ).not.toBeInTheDocument();
    expect(
      section("Rank").queryByText(/^The rank is the whole household's/),
    ).not.toBeInTheDocument();
  });

  it("aGuestSeesTheHouseholdWithNoSwitch", async () => {
    const { urls } = renderAt(`${MONTH}?scope=me`, {
      body: monthly,
      role: "guest",
    });
    await title("November 2026 recap");
    expect(
      screen.queryByRole("radio", { name: "Just me" }),
    ).not.toBeInTheDocument();
    expect(urls.filter((u) => u.includes("/recaps/"))).toEqual([
      "/api/v1/reports/recaps/monthly/2026-11?scope=household",
    ]);
  });

  it("aFirstMonthWithNothingToCompareStillReads", async () => {
    renderAt(MONTH, {
      body: {
        ...monthly,
        previousMonth: null,
        rank: { held: null, changes: [] },
        summary: {
          ...monthly.summary,
          savingsRate: null,
          previous: null,
          average: null,
        },
        netWorth: null,
        averageMonths: 0,
        biggestChanges: [],
        largestTransactions: [],
        tags: [],
      },
    });
    await title("November 2026 recap");
    expect(screen.getByText("No rank yet")).toBeInTheDocument();
    expect(screen.getByText("No rank changes")).toBeInTheDocument();
    expect(
      screen.getByText("Nothing earlier to compare with yet."),
    ).toBeInTheDocument();
    expect(screen.getByText("No balances in this period.")).toBeInTheDocument();
  });

  it("aMonthThatIsNotOverSaysSo", async () => {
    renderAt("/reports/recaps/monthly/2026-12", {
      body: { status: 400, error: "validation_failed" },
      status: 400,
    });
    expect(await screen.findByRole("alert")).toHaveTextContent(
      "There's no recap for this period.",
    );
  });
});

describe("YearlyRecapPage", () => {
  it("theYearSoFarComparesWithTheSameDaysLastYear", async () => {
    renderAt(YEAR, { body: yearly });
    await title("2026 recap");
    expect(screen.getByText("Year to date")).toBeInTheDocument();
    expect(
      screen.getByText("$200.00 less than the same days in 2025"),
    ).toBeInTheDocument();
    expect(
      section("Rank").getByText("Started the year at Silver"),
    ).toBeInTheDocument();
  });

  it("showsYearsSavedTowardLegend", async () => {
    renderAt(YEAR, { body: yearly });
    await title("2026 recap");
    const legend = section("Progress toward Legend");
    expect(
      legend.getByText("11.5 of 25 years of expenses saved"),
    ).toBeInTheDocument();
    expect(
      legend.getByText("1.5 more years than at the start"),
    ).toBeInTheDocument();
    expect(
      legend.getByRole("row", { name: /^Dec 30, 2026/ }),
    ).toHaveTextContent("$460,000.00$40,000.0011.5");
  });

  it("legendWithoutEnoughHistorySaysSo", async () => {
    const point = {
      assets: "100.00",
      yearlySpending: null,
      yearsCovered: null,
    };
    renderAt(YEAR, {
      body: {
        ...yearly,
        legend: {
          start: { ...point, date: "2026-01-01" },
          end: { ...point, date: "2026-12-30" },
          yearsChange: null,
          targetYears: 25,
        },
      },
    });
    await title("2026 recap");
    expect(
      section("Progress toward Legend").getByText(
        /^There isn't enough history yet/,
      ),
    ).toBeInTheDocument();
  });

  it("namesTheBestAndLowestMonthsAndLinksOnlyFinishedOnes", async () => {
    renderAt(YEAR, { body: yearly });
    await title("2026 recap");
    const months = section("Month by month");
    expect(months.getByText("October 2026, 42% saved")).toBeInTheDocument();
    await userEvent.click(months.getByRole("radio", { name: "Table" }));
    const row = (name: RegExp) => months.getByRole("row", { name });
    expect(row(/October 2026/)).toHaveTextContent("Best month");
    expect(row(/November 2026/)).toHaveTextContent("Lowest month");
    expect(row(/December 2026/)).toHaveTextContent("So far");
    expect(
      months.getAllByRole("link").map((link) => link.getAttribute("href")),
    ).toEqual([
      "/reports/recaps/monthly/2026-10",
      "/reports/recaps/monthly/2026-11",
    ]);
  });

  it("chartsPrintTheirTables", async () => {
    renderAt(YEAR, { body: yearly });
    await title("2026 recap");
    const printed = [...document.querySelectorAll("[data-print-table]")];
    expect(printed).toHaveLength(2);
    expect(printed[0]).toHaveTextContent("Food");
    expect(printed[0]).toHaveTextContent("-10%");
    expect(printed[1]).toHaveTextContent("Best month");
    expect(document.querySelectorAll("[data-recap-section]")).toHaveLength(7);
    expect(document.querySelectorAll("[data-recap-break]")).toHaveLength(1);
  });

  it("justMeLegendShowsItsOwnHouseholdNoteOnlyWhenMultiPerson", async () => {
    const { urls } = renderAt(`${YEAR}?scope=me`, { body: yearly, people: 2 });
    await title("2026 recap");
    expect(urls).toContain("/api/v1/reports/recaps/yearly/2026?scope=me");
    expect(
      section("Progress toward Legend").getByText(
        "Progress toward Legend is the whole household's, from its shared accounts.",
      ),
    ).toBeInTheDocument();
  });

  it("aOnePersonHouseholdHidesTheHouseholdLegendNote", async () => {
    const { urls } = renderAt(YEAR, { body: yearly, people: 1 });
    await title("2026 recap");
    expect(urls).toContain("/api/v1/reports/recaps/yearly/2026?scope=me");
    expect(
      section("Progress toward Legend").queryByText(
        /^Progress toward Legend is the whole household's/,
      ),
    ).not.toBeInTheDocument();
  });

  it("aFirstYearHasNoYearToCompareWith", async () => {
    renderAt(YEAR, {
      body: {
        ...yearly,
        previousFrom: null,
        summary: { ...yearly.summary, previous: null },
      },
    });
    await title("2026 recap");
    const groups = section("Spending by category group");
    expect(groups.queryByText(/^Solid bar/)).not.toBeInTheDocument();
    await userEvent.click(groups.getByRole("radio", { name: "Table" }));
    expect(
      groups.getAllByRole("columnheader").map((th) => th.textContent),
    ).toEqual(["Category group", "2026", "Share"]);
  });
});
