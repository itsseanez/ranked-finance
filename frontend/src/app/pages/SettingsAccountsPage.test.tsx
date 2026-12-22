import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { render, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { createMemoryRouter, RouterProvider } from "react-router";
import { afterEach, describe, expect, it, vi } from "vitest";
import { SettingsAccountsPage } from "@/app/pages/SettingsAccountsPage";
import { AddAccountContext } from "@/lib/add-account";

const group = (key: string, total: string, accounts: unknown[] = []) => ({
  key,
  total,
  accountCount: accounts.length,
  accounts,
});

const netWorth = {
  total: "-4700.00",
  changeThisWeek: "0",
  currency: "USD",
  groups: [
    group("cash", "300.00", [
      {
        id: "a1",
        name: "Checking",
        kind: "cash",
        balance: "300.00",
        connectionStatus: "needs_reconnect",
      },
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

function renderPage(
  overrides: { netWorth?: unknown; accounts?: unknown } = {},
) {
  vi.stubGlobal(
    "fetch",
    vi.fn(async (url: string) =>
      Response.json(
        url === "/api/v1/net-worth"
          ? (overrides.netWorth ?? netWorth)
          : url === "/api/v1/accounts"
            ? (overrides.accounts ?? accounts)
            : [],
      ),
    ),
  );
  const open = vi.fn();
  const router = createMemoryRouter(
    [{ path: "/settings/accounts", element: <SettingsAccountsPage /> }],
    { initialEntries: ["/settings/accounts"] },
  );
  render(
    <QueryClientProvider client={new QueryClient()}>
      <AddAccountContext.Provider value={open}>
        <RouterProvider router={router} />
      </AddAccountContext.Provider>
    </QueryClientProvider>,
  );
  return { open };
}

afterEach(() => {
  vi.unstubAllGlobals();
});

describe("SettingsAccountsPage", () => {
  it("settingsAccountsListsHiddenAndClosedLast", async () => {
    const user = userEvent.setup();
    renderPage();

    const cash = await screen.findByRole("region", { name: "Cash" });
    const checking = within(cash).getByRole("link", { name: /Checking/ });
    expect(checking).toHaveAttribute("href", "/accounts/a1");
    expect(checking).toHaveTextContent("$300");
    expect(checking).toHaveTextContent("Needs reconnect");
    const loans = screen.getByRole("region", { name: "Loans" });
    expect(
      within(loans).getByRole("link", { name: /Car loan/ }),
    ).toHaveTextContent("-$5,000");
    // A type with no accounts has no group here.
    expect(
      screen.queryByRole("region", { name: "Investments" }),
    ).not.toBeInTheDocument();

    const hidden = await screen.findByRole("region", {
      name: "Hidden and closed",
    });
    const regions = screen.getAllByRole("region");
    expect(regions.at(-1)).toBe(hidden);
    await user.click(
      within(hidden).getByRole("button", { name: /Hidden and closed/ }),
    );
    const oldSavings = within(hidden).getByRole("link", {
      name: /Old savings/,
    });
    expect(oldSavings).toHaveAttribute("href", "/accounts/a3");
    expect(within(oldSavings).getByText("Hidden")).toBeInTheDocument();
    const closed = within(hidden).getByRole("link", { name: /Closed card/ });
    expect(closed).toHaveAttribute("href", "/accounts/a4");
    expect(within(closed).getByText("Closed")).toBeInTheDocument();
    expect(
      within(hidden).queryByRole("link", { name: /Checking/ }),
    ).not.toBeInTheDocument();
  });

  it("settingsAccountsButtonOpensTheTypeList", async () => {
    const user = userEvent.setup();
    const { open } = renderPage();
    await screen.findByRole("region", { name: "Cash" });

    const connect = screen.getAllByRole("button", {
      name: "Connect an account",
    });
    expect(connect).toHaveLength(1);
    await user.click(connect[0]);

    expect(open).toHaveBeenCalledTimes(1);
    expect(open).toHaveBeenCalledWith(undefined, { chooseType: "all" });
  });

  it("noAccountsSaysSo", async () => {
    renderPage({
      netWorth: { total: "0", currency: "USD", groups: [] },
      accounts: [],
    });

    expect(await screen.findByText("No accounts yet")).toBeInTheDocument();
    expect(
      screen.getAllByRole("button", { name: "Connect an account" }),
    ).toHaveLength(1);
  });

  it("everyAccountHiddenOrClosedDoesNotSayNoAccounts", async () => {
    renderPage({
      netWorth: {
        total: "0",
        currency: "USD",
        groups: [group("cash", "0")],
      },
      accounts: [
        { id: "a3", name: "Old savings", kind: "cash", hidden: true },
        { id: "a4", name: "Closed card", kind: "debt", closedOn: "2026-10-01" },
      ],
    });

    expect(
      await screen.findByRole("region", { name: "Hidden and closed" }),
    ).toBeInTheDocument();
    expect(screen.queryByText("No accounts yet")).not.toBeInTheDocument();
  });
});
