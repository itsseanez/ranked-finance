import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { render, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { createMemoryRouter, RouterProvider } from "react-router";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { TagReportPage } from "@/features/reports/TagReportPage";

class NoResize {
  observe() {}
  unobserve() {}
  disconnect() {}
}

const totals = (spending: string, income = "0.00", net = `-${spending}`) => ({
  spending,
  income,
  net,
  count: 1,
});
const report = {
  tag: { id: "g1", name: "Trip", color: "sky" },
  currency: "USD",
  today: "2026-12-30",
  firstDate: "2026-11-05",
  lastDate: "2026-12-02",
  thisMonth: totals("20.00"),
  thisYear: totals("120.50"),
  sinceFirst: totals("120.50"),
  monthlyTrend: [
    { month: "2026-11", spending: "100.50", income: "0.00", net: "-100.50" },
    { month: "2026-12", spending: "20.00", income: "0.00", net: "-20.00" },
  ],
  spending: {
    groups: [
      {
        key: "food",
        amount: "120.50",
        previous: "0.00",
        categories: [{ key: "food.coffee", amount: "20.00", previous: "0.00" }],
      },
    ],
    topMerchants: [
      {
        merchantKey: "CAFE",
        merchant: "Cafe",
        spending: "20.00",
        count: 1,
      },
    ],
  },
};
const withIncome = {
  ...report,
  sinceFirst: totals("120.50", "300.00", "179.50"),
  monthlyTrend: [
    report.monthlyTrend[0],
    { month: "2026-12", spending: "20.00", income: "300.00", net: "280.00" },
  ],
};
const empty = {
  ...report,
  firstDate: null,
  lastDate: null,
  monthlyTrend: [],
  spending: null,
  income: null,
};

function renderPage({
  body = report as object,
  status = 200,
  role = "member",
  people = 2,
  path = "/reports/tags/g1",
} = {}) {
  const urls: string[] = [];
  vi.stubGlobal(
    "fetch",
    vi.fn(async (url: string) => {
      urls.push(url);
      if (url === "/api/v1/me") return Response.json({ id: "u1", role });
      if (url === "/api/v1/household")
        return Response.json({ people: Array.from({ length: people }) });
      if (url.startsWith("/api/v1/reports/tags/"))
        return Response.json(body, { status });
      if (url.startsWith("/api/v1/reports/transactions/summary"))
        return Response.json({ count: 0 });
      if (url.startsWith("/api/v1/reports/transactions"))
        return Response.json({ items: [], days: [], next: null });
      if (url === "/api/v1/categories")
        return Response.json([
          {
            key: "food",
            name: "Food",
            categories: [{ key: "food.coffee", name: "Coffee" }],
          },
        ]);
      return Response.json([]);
    }),
  );
  const router = createMemoryRouter(
    [{ path: "/reports/tags/:id", element: <TagReportPage /> }],
    { initialEntries: [path] },
  );
  render(
    <QueryClientProvider client={new QueryClient()}>
      <RouterProvider router={router} />
    </QueryClientProvider>,
  );
  const lastList = () =>
    urls.filter((u) => u.startsWith("/api/v1/reports/transactions?")).at(-1);
  return { urls, lastList };
}

beforeEach(() => {
  vi.stubGlobal("ResizeObserver", NoResize);
  localStorage.clear();
});
afterEach(() => vi.unstubAllGlobals());

const card = (name: string) => within(screen.getByRole("region", { name }));

describe("TagReportPage", () => {
  it("showsTheTotalsAndListsTheSameTransactions", async () => {
    const { lastList } = renderPage();
    expect(
      await screen.findByRole("heading", { level: 1, name: "Trip" }),
    ).toBeInTheDocument();
    const since = screen.getByText("Since Nov 5, 2026").parentElement;
    expect(since).toHaveTextContent("$120.50");
    // No income on this tag, so there's no income or net to read.
    expect(screen.queryByText(/^Net/)).not.toBeInTheDocument();
    await vi.waitFor(() =>
      expect(lastList()).toContain(
        "range=custom%3A2026-11-05..2026-12-30&scope=household&tagId=g1&flow=income_spending",
      ),
    );
    expect(
      screen.getByRole("link", { name: "Open in Reports" }),
    ).toHaveAttribute("href", "/reports?tagId=g1");
    expect(
      screen.getByRole("link", { name: "Export Trip as CSV" }),
    ).toHaveAttribute("href", "/api/v1/reports/tags/g1.csv?scope=household");
  });

  it("showsIncomeAndNetWhenTheTagHasIncome", async () => {
    renderPage({ body: withIncome });
    const since = (await screen.findByText("Since Nov 5, 2026")).parentElement;
    expect(since).toHaveTextContent("Income $300.00");
    expect(since).toHaveTextContent("Net +$179.50");
  });

  it("aBreakdownNarrowsTheListAndTheChipClearsIt", async () => {
    const { lastList } = renderPage();
    await screen.findByRole("heading", { level: 1, name: "Trip" });
    await userEvent.click(
      card("By category").getByRole("radio", { name: "Table" }),
    );
    await userEvent.click(
      card("By category").getByRole("button", {
        name: /^Show the categories in Food/,
      }),
    );
    await userEvent.click(
      card("By category").getByRole("button", {
        name: "Show the transactions for Coffee",
      }),
    );
    await vi.waitFor(() =>
      expect(lastList()).toContain("categoryKey=food.coffee&tagId=g1"),
    );
    await userEvent.click(
      screen.getByRole("button", { name: "Remove Coffee" }),
    );
    expect(
      screen.queryByRole("button", { name: "Remove Coffee" }),
    ).not.toBeInTheDocument();

    await userEvent.click(
      card("By merchant").getByRole("radio", { name: "Table" }),
    );
    await userEvent.click(
      card("By merchant").getByRole("button", {
        name: "Show the transactions for Cafe",
      }),
    );
    await vi.waitFor(() =>
      expect(lastList()).toContain("merchantKey=CAFE&tagId=g1"),
    );
  });

  it("aMonthInTheTrendTableOpensThatMonth", async () => {
    const { lastList } = renderPage();
    await screen.findByRole("heading", { level: 1, name: "Trip" });
    await userEvent.click(
      card("Monthly trend").getByRole("radio", { name: "Table" }),
    );
    await userEvent.click(
      card("Monthly trend").getByRole("button", {
        name: "Show the transactions for Spending, November 2026",
      }),
    );
    await vi.waitFor(() =>
      expect(lastList()).toContain("range=custom%3A2026-11-01..2026-11-30"),
    );
  });

  it("justMeAsksForYourOwnAccounts", async () => {
    const { urls } = renderPage();
    await userEvent.click(
      await screen.findByRole("radio", { name: "Just me" }),
    );
    await vi.waitFor(() =>
      expect(urls).toContain("/api/v1/reports/tags/g1?scope=me"),
    );
  });

  it("aGuestSeesTheHouseholdWithNoSwitch", async () => {
    const { urls } = renderPage({
      role: "guest",
      path: "/reports/tags/g1?scope=me",
    });
    await screen.findByRole("heading", { level: 1, name: "Trip" });
    expect(
      screen.queryByRole("radio", { name: "Just me" }),
    ).not.toBeInTheDocument();
    expect(urls).not.toContain("/api/v1/reports/tags/g1?scope=me");
  });

  it("oneOnTheirOwnIsAlwaysJustMe", async () => {
    const { urls } = renderPage({ people: 1 });
    await screen.findByRole("heading", { level: 1, name: "Trip" });
    expect(
      screen.queryByRole("radio", { name: "Household" }),
    ).not.toBeInTheDocument();
    expect(urls.filter((u) => u.startsWith("/api/v1/reports/tags/"))).toEqual([
      "/api/v1/reports/tags/g1?scope=me",
    ]);
  });

  it("aTagWithNothingCountedSaysSo", async () => {
    renderPage({ body: empty });
    expect(
      await screen.findByText(/^No spending or income has this tag yet/),
    ).toBeInTheDocument();
    expect(screen.queryByRole("region")).not.toBeInTheDocument();
  });

  it("anUnknownTagSaysItMayBeGone", async () => {
    renderPage({ body: { status: 404, error: "not_found" }, status: 404 });
    expect(await screen.findByRole("alert")).toHaveTextContent(
      "This tag doesn't exist.",
    );
    expect(screen.getByRole("link", { name: "Reports" })).toHaveAttribute(
      "href",
      "/reports",
    );
  });
});
