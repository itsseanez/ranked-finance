import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { render, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { createMemoryRouter, RouterProvider } from "react-router";
import { afterEach, describe, expect, it, vi } from "vitest";
import { AccountsPage } from "@/app/pages/AccountsPage";
import { AddAccountContext } from "@/lib/add-account";

// jsdom has no layout, so the chart's ResponsiveContainer needs a stand-in ResizeObserver.
class NoResize {
  observe() {}
  unobserve() {}
  disconnect() {}
}

const group = (key: string, total: string, accounts: unknown[] = []) => ({
  key,
  total,
  accountCount: accounts.length,
  accounts,
});

const netWorth = {
  total: "1234.56",
  changeThisWeek: "12.00",
  currency: "USD",
  groups: [
    group("cash", "300.00", [
      { id: "a1", name: "Checking", kind: "cash", balance: "300.00" },
    ]),
    group("investments", "0"),
    group("credit_cards", "0"),
    group("loans", "-5000.00", [
      { id: "a2", name: "Car loan", kind: "debt", balance: "5000.00" },
    ]),
    group("property", "0"),
  ],
};

const accounts = [
  { id: "a1", name: "Checking", kind: "cash", hidden: false },
  { id: "a3", name: "Old savings", kind: "cash", hidden: true },
  { id: "a4", name: "Closed card", kind: "debt", closedOn: "2026-10-01" },
];

function renderAt(path: string) {
  const fetch = vi.fn(async (url: string) =>
    Response.json(
      url === "/api/v1/accounts"
        ? accounts
        : url === "/api/v1/net-worth"
          ? netWorth
          : url.startsWith("/api/v1/net-worth/history")
            ? {
                points: [
                  { date: "2026-12-21", value: "1200.00" },
                  { date: "2026-12-22", value: "1210.00" },
                ],
              }
            : [],
    ),
  );
  vi.stubGlobal("fetch", fetch);
  vi.stubGlobal("ResizeObserver", NoResize);
  const open = vi.fn();
  const router = createMemoryRouter(
    [
      { path: "/accounts", element: <AccountsPage /> },
      { path: "/accounts/:id", element: <p>Account detail</p> },
      { path: "/settings", element: <p>Settings</p> },
    ],
    { initialEntries: [path] },
  );
  render(
    <QueryClientProvider client={new QueryClient()}>
      <AddAccountContext.Provider value={open}>
        <RouterProvider router={router} />
      </AddAccountContext.Provider>
    </QueryClientProvider>,
  );
  return { open, router, fetch };
}

/** A section's header button: its name starts with the group's label. */
const sectionButton = (name: string) =>
  screen.findByRole("button", { name: new RegExp(`^${name}\\b`) });

afterEach(() => {
  vi.unstubAllGlobals();
});

describe("AccountsPage", () => {
  it("connectOpensThePopUp", async () => {
    const { open } = renderAt("/accounts");

    await userEvent.click(
      await screen.findByRole("button", { name: "Connect an account" }),
    );

    expect(open).toHaveBeenCalledTimes(1);
    expect(open).toHaveBeenCalledWith();
  });

  it("showsNetWorthAndASectionPerType", async () => {
    renderAt("/accounts");

    expect(await screen.findByText("$1,234.56")).toBeInTheDocument();
    expect(await sectionButton("Cash")).toHaveAttribute(
      "aria-expanded",
      "true",
    );
    expect(await sectionButton("Loans")).toHaveAttribute(
      "aria-expanded",
      "true",
    );
    expect(screen.getByRole("link", { name: /Checking/ })).toHaveAttribute(
      "href",
      "/accounts/a1",
    );
  });

  it("filterNarrowsChartAndList", async () => {
    const { router, fetch } = renderAt("/accounts");
    await sectionButton("Cash");

    await userEvent.click(screen.getByRole("radio", { name: "Loans" }));

    expect(router.state.location.search).toBe("?type=loans");
    await vi.waitFor(() =>
      expect(
        fetch.mock.calls.some(([url]) =>
          String(url).includes(
            "/api/v1/net-worth/history?range=30d&group=loans",
          ),
        ),
      ).toBe(true),
    );
    expect(await sectionButton("Loans")).toBeInTheDocument();
    expect(
      screen.queryByRole("button", { name: /^Cash\b/ }),
    ).not.toBeInTheDocument();
  });

  it("filterFromTheUrlKeepsTheChartRange", async () => {
    const { router, fetch } = renderAt("/accounts?type=cash");
    await sectionButton("Cash");

    await userEvent.click(screen.getByRole("button", { name: "1Y" }));
    await userEvent.click(screen.getByRole("radio", { name: "All" }));

    expect(router.state.location.search).toBe("");
    await vi.waitFor(() =>
      expect(fetch.mock.calls.map(([url]) => String(url))).toContain(
        "/api/v1/net-worth/history?range=1y",
      ),
    );
    expect(fetch.mock.calls.map(([url]) => String(url))).toContain(
      "/api/v1/net-worth/history?range=1y&group=cash",
    );
  });

  it("sectionCollapses", async () => {
    renderAt("/accounts");
    const cash = await sectionButton("Cash");
    expect(screen.getByRole("link", { name: /Checking/ })).toBeVisible();

    await userEvent.click(cash);

    expect(cash).toHaveAttribute("aria-expanded", "false");
    expect(
      screen.queryByRole("link", { name: /Checking/ }),
    ).not.toBeInTheDocument();
    expect(await sectionButton("Loans")).toHaveAttribute(
      "aria-expanded",
      "true",
    );
  });

  it("summarySplitsAssetsAndLiabilities", async () => {
    renderAt("/accounts");
    const summary = await screen.findByRole("complementary", {
      name: "Summary",
    });

    const assets = within(summary).getByRole("list", { name: "Assets" });
    expect(within(assets).getByText("Cash")).toBeInTheDocument();
    expect(within(assets).getByText("$300")).toBeInTheDocument();
    expect(within(assets).queryByText("Investments")).not.toBeInTheDocument();
    expect(within(assets).queryByText("Loans")).not.toBeInTheDocument();

    const liabilities = within(summary).getByRole("list", {
      name: "Liabilities",
    });
    expect(within(liabilities).getByText("Loans")).toBeInTheDocument();
    expect(within(liabilities).getByText("-$5,000")).toBeInTheDocument();
    expect(
      within(liabilities).queryByText("Credit cards"),
    ).not.toBeInTheDocument();
  });

  it("hiddenAndClosedAreReachable", async () => {
    renderAt("/accounts");
    const toggle = await screen.findByRole("button", {
      name: /Hidden and closed/,
    });
    expect(toggle).toHaveAttribute("aria-expanded", "false");
    expect(
      screen.queryByRole("link", { name: /Old savings/ }),
    ).not.toBeInTheDocument();

    await userEvent.click(toggle);

    const hidden = screen.getByRole("link", { name: /Old savings/ });
    expect(hidden).toHaveAttribute("href", "/accounts/a3");
    expect(within(hidden).getByText("Hidden")).toBeInTheDocument();
    const closed = screen.getByRole("link", { name: /Closed card/ });
    expect(closed).toHaveAttribute("href", "/accounts/a4");
    expect(within(closed).getByText("Closed")).toBeInTheDocument();
    expect(
      screen.queryByRole("link", { name: /^Checking Hidden/ }),
    ).not.toBeInTheDocument();
  });

  it("accountParamRedirectsToDetail", async () => {
    const { router } = renderAt("/accounts?account=a2");

    expect(await screen.findByText("Account detail")).toBeInTheDocument();
    expect(router.state.location.pathname).toBe("/accounts/a2");
    expect(router.state.historyAction).toBe("REPLACE");
  });

  it("viewBankRedirectsToSettings", async () => {
    const { router } = renderAt("/accounts?view=bank");

    expect(await screen.findByText("Settings")).toBeInTheDocument();
    expect(router.state.location.pathname).toBe("/settings");
    expect(router.state.location.hash).toBe("#institutions");
  });

  it("connectionHashRedirectsToSettings", async () => {
    const { router } = renderAt("/accounts#connection-c1");

    expect(await screen.findByText("Settings")).toBeInTheDocument();
    expect(router.state.location.pathname).toBe("/settings");
    expect(router.state.location.hash).toBe("#connection-c1");
  });

  it("addParamOpensThePopUpOnceAndKeepsType", async () => {
    const { open, router } = renderAt("/accounts?add=investment&type=loans");

    await sectionButton("Loans");

    expect(open).toHaveBeenCalledTimes(1);
    expect(open).toHaveBeenCalledWith("investment");
    expect(router.state.location.search).toBe("?type=loans");
  });

  it("unknownAddParamIsRemovedWithoutOpening", async () => {
    const { open, router } = renderAt("/accounts?add=bogus");

    await screen.findByRole("button", { name: "Connect an account" });

    expect(open).not.toHaveBeenCalled();
    expect(router.state.location.search).toBe("");
  });
});
