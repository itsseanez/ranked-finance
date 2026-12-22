import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { render, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { MemoryRouter, Route, Routes } from "react-router";
import { afterEach, describe, expect, it, vi } from "vitest";
import { AccountsPanel } from "@/features/accounts/AccountsPanel";
import { AddAccountContext, AddAssetContext } from "@/lib/add-account";
import type { NetWorth } from "@/lib/net-worth";

afterEach(() => {
  localStorage.clear();
  vi.unstubAllGlobals();
  vi.restoreAllMocks();
});

const account = (id: string, name: string, extra = {}) => ({
  id,
  name,
  kind: "cash",
  balance: "100.00",
  currency: "USD",
  ...extra,
});

const data: NetWorth = {
  total: "1000.00",
  currency: "USD",
  groups: [
    {
      key: "cash",
      total: "12400.00",
      accountCount: 2,
      accounts: [
        account("a1", "Checking"),
        account("a2", "Savings", { connectionStatus: "needs_reconnect" }),
      ],
    },
    {
      key: "investments",
      total: "88000.00",
      accountCount: 1,
      accounts: [account("a3", "Brokerage", { kind: "investment" })],
    },
    {
      key: "credit_cards",
      total: "500.00",
      accountCount: 1,
      accounts: [account("a4", "Visa", { kind: "debt" })],
    },
    {
      key: "loans",
      total: "20000.00",
      accountCount: 1,
      accounts: [account("a5", "Car loan", { kind: "debt" })],
    },
    {
      key: "property",
      total: "310000.00",
      accountCount: 1,
      accounts: [account("a6", "House", { kind: "other" })],
    },
  ],
};

function renderPanel(
  netWorth: NetWorth = data,
  path = "/",
  open = vi.fn(),
  openAsset = vi.fn(),
) {
  vi.stubGlobal(
    "fetch",
    vi.fn(async () => Response.json(netWorth)),
  );
  const client = new QueryClient({
    defaultOptions: { queries: { retry: false } },
  });
  const view = (
    <QueryClientProvider client={client}>
      <AddAccountContext.Provider value={open}>
        <AddAssetContext.Provider value={openAsset}>
          <MemoryRouter initialEntries={[path]}>
            <Routes>
              <Route path="*" element={<AccountsPanel id="panel" />} />
            </Routes>
          </MemoryRouter>
        </AddAssetContext.Provider>
      </AddAccountContext.Provider>
    </QueryClientProvider>
  );
  return { open, openAsset, ...render(view), view };
}

describe("AccountsPanel", () => {
  it("panelGroupsByTabWithServerSubtotals", async () => {
    const user = userEvent.setup();
    renderPanel();
    await screen.findByRole("button", { name: /Cash/ });
    // All shows every group.
    expect(screen.getByRole("button", { name: /Credit cards/ })).toBeVisible();
    // Group headers sit under the shell's landmark: no region or h2 per group.
    expect(screen.queryAllByRole("region")).toHaveLength(0);
    expect(screen.getAllByRole("heading", { level: 3 })).toHaveLength(5);

    await user.click(screen.getByRole("radio", { name: "Assets" }));
    expect(
      screen.getByRole("button", { name: /Cash.*\$12,400/ }),
    ).toBeVisible();
    expect(
      screen.getByRole("button", { name: /Investments.*\$88,000/ }),
    ).toBeVisible();
    expect(
      screen.getByRole("button", { name: /Property.*\$310,000/ }),
    ).toBeVisible();
    expect(screen.queryByRole("button", { name: /Credit cards/ })).toBeNull();
    expect(screen.queryByRole("button", { name: /Loans/ })).toBeNull();

    await user.click(screen.getByRole("radio", { name: "Debts" }));
    expect(
      screen.getByRole("button", { name: /Credit cards.*\$500/ }),
    ).toBeVisible();
    expect(
      screen.getByRole("button", { name: /Loans.*\$20,000/ }),
    ).toBeVisible();
    expect(screen.queryByRole("button", { name: /Cash/ })).toBeNull();
  });

  it("allIsTheDefaultTabAndTheTabIsRemembered", async () => {
    const user = userEvent.setup();
    const first = renderPanel();
    await screen.findByRole("button", { name: /Cash/ });
    expect(screen.getByRole("radio", { name: "All" })).toBeChecked();
    await user.click(screen.getByRole("radio", { name: "Debts" }));
    first.unmount();

    renderPanel();
    await screen.findByRole("button", { name: /Loans/ });
    expect(screen.getByRole("radio", { name: "Debts" })).toBeChecked();
  });

  it("aGroupCollapsesAndStaysCollapsed", async () => {
    const user = userEvent.setup();
    const first = renderPanel();
    const header = await screen.findByRole("button", { name: /Cash/ });
    expect(header).toHaveAttribute("aria-expanded", "true");
    await user.click(header);
    expect(header).toHaveAttribute("aria-expanded", "false");
    first.unmount();

    renderPanel();
    const again = await screen.findByRole("button", { name: /Cash/ });
    expect(again).toHaveAttribute("aria-expanded", "false");
    expect(screen.queryByRole("link", { name: /Checking/ })).toBeNull();
  });

  it("aGroupWithOnlyHiddenAccountsStillShowsItsTotal", async () => {
    renderPanel({
      ...data,
      groups: [
        { key: "property", total: "40000.00", accountCount: 0, accounts: [] },
        { key: "loans", total: "0.00", accountCount: 0, accounts: [] },
      ],
    });
    expect(
      await screen.findByRole("button", { name: /Property.*\$40,000/ }),
    ).toBeVisible();
    expect(screen.queryByRole("button", { name: /Loans/ })).toBeNull();
  });

  it("theCurrentAccountIsMarked", async () => {
    renderPanel(data, "/accounts/a1");
    const current = await screen.findByRole("link", { name: /Checking/ });
    expect(current).toHaveAttribute("aria-current", "page");
    expect(screen.getByRole("link", { name: /Savings/ })).not.toHaveAttribute(
      "aria-current",
    );
  });

  it("aHiddenAccountsDetailMarksNothing", async () => {
    renderPanel(data, "/accounts/hidden-one");
    await screen.findByRole("link", { name: /Checking/ });
    for (const link of screen.getAllByRole("link"))
      expect(link).not.toHaveAttribute("aria-current");
  });

  it("warningsShowAndNormalRowsDont", async () => {
    renderPanel();
    const savings = await screen.findByRole("link", { name: /Savings/ });
    expect(within(savings).getByText("Needs reconnect")).toBeVisible();
    const checking = screen.getByRole("link", { name: /Checking/ });
    expect(
      within(checking).queryByText(/reconnect|Updated|Entered/),
    ).toBeNull();
  });

  it("addAssetOffersThreeKinds", async () => {
    const user = userEvent.setup();
    const { open, openAsset } = renderPanel();
    await screen.findByRole("button", { name: /Cash/ });
    await user.click(screen.getByRole("button", { name: "Add asset" }));
    expect(
      screen.getByRole("menuitem", { name: "Cash account" }),
    ).toBeVisible();
    expect(screen.getByRole("menuitem", { name: "Investment" })).toBeVisible();
    expect(
      screen.getByRole("menuitem", { name: "Home, car, or other" }),
    ).toBeVisible();

    await user.click(screen.getByRole("menuitem", { name: "Investment" }));
    expect(open).toHaveBeenCalledWith("investment");

    await user.click(screen.getByRole("button", { name: "Add asset" }));
    await user.click(screen.getByRole("menuitem", { name: "Cash account" }));
    expect(open).toHaveBeenLastCalledWith("cash");

    await user.click(screen.getByRole("button", { name: "Add asset" }));
    await user.click(
      screen.getByRole("menuitem", { name: "Home, car, or other" }),
    );
    expect(openAsset).toHaveBeenCalledTimes(1);
  });

  it("addDebtOpensDebt", async () => {
    const user = userEvent.setup();
    const { open } = renderPanel();
    await screen.findByRole("button", { name: /Cash/ });
    await user.click(screen.getByRole("button", { name: "Add debt" }));
    expect(open).toHaveBeenCalledWith("debt");
  });

  it("emptyStateOffersBothAdds", async () => {
    renderPanel({ ...data, groups: [] });
    expect(await screen.findByText("No accounts yet")).toBeVisible();
    expect(screen.getByRole("button", { name: "Add asset" })).toBeVisible();
    expect(screen.getByRole("button", { name: "Add debt" })).toBeVisible();
  });

  it("emptyStateOffersBothAddsWhateverTheSavedTab", async () => {
    localStorage.setItem("accounts-panel-tab", "debts");
    renderPanel({ ...data, groups: [] });
    expect(await screen.findByText("No accounts yet")).toBeVisible();
    expect(screen.getByRole("button", { name: "Add asset" })).toBeVisible();
    expect(screen.getByRole("button", { name: "Add debt" })).toBeVisible();
  });

  it("storageThrowingFallsBackToDefaults", async () => {
    vi.spyOn(Storage.prototype, "getItem").mockImplementation(() => {
      throw new Error("blocked");
    });
    vi.spyOn(Storage.prototype, "setItem").mockImplementation(() => {
      throw new Error("blocked");
    });
    renderPanel();
    const header = await screen.findByRole("button", { name: /Cash/ });
    expect(screen.getByRole("radio", { name: "All" })).toBeChecked();
    expect(header).toHaveAttribute("aria-expanded", "true");
  });
});
