import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { act, render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import type { ComponentProps } from "react";
import { MemoryRouter, Route, Routes } from "react-router";
import { afterEach, describe, expect, it, vi } from "vitest";
import { AccountsPanel } from "@/features/accounts/AccountsPanel";
import { AddAccountContext, AddAssetContext } from "@/lib/add-account";
import type { components } from "@/lib/api-schema";
import type { NetWorth } from "@/lib/net-worth";
import { netWorthQueryKey } from "@/lib/query-keys";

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

type Sparklines = components["schemas"]["SparklinesResponse"];

const noLines: Sparklines = { accounts: [], groups: [] };
const line = ["1.00", "2.00", "3.00"];

function renderPanel(
  netWorth: NetWorth = data,
  path = "/",
  open = vi.fn(),
  openAsset = vi.fn(),
  sparklines: Sparklines | number = noLines,
  props: Partial<ComponentProps<typeof AccountsPanel>> = {},
) {
  const fetchMock = vi.fn(async (input: RequestInfo | URL) => {
    if (String(input).includes("/sparklines"))
      return typeof sparklines === "number"
        ? new Response("{}", { status: sparklines })
        : Response.json(sparklines);
    return Response.json(netWorth);
  });
  vi.stubGlobal("fetch", fetchMock);
  const client = new QueryClient({
    defaultOptions: { queries: { retry: false } },
  });
  const view = (
    <QueryClientProvider client={client}>
      <AddAccountContext.Provider value={open}>
        <AddAssetContext.Provider value={openAsset}>
          <MemoryRouter initialEntries={[path]}>
            <Routes>
              <Route
                path="*"
                element={<AccountsPanel id="panel" {...props} />}
              />
            </Routes>
          </MemoryRouter>
        </AddAssetContext.Provider>
      </AddAccountContext.Provider>
    </QueryClientProvider>
  );
  return { open, openAsset, client, fetchMock, ...render(view), view };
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

  it("newButtonLabelFollowsTheTab", async () => {
    const user = userEvent.setup();
    const { open } = renderPanel();
    await screen.findByRole("button", { name: /Cash/ });
    expect(screen.getByRole("button", { name: "New account" })).toBeVisible();
    await user.click(screen.getByRole("radio", { name: "Assets" }));
    expect(screen.getByRole("button", { name: "New asset" })).toBeVisible();
    await user.click(screen.getByRole("radio", { name: "Debts" }));
    await user.click(screen.getByRole("button", { name: "New debt" }));
    expect(open).toHaveBeenCalledWith(undefined, { chooseType: "debt" });
    expect(screen.queryByRole("button", { name: "Add asset" })).toBeNull();
    expect(screen.queryByRole("button", { name: "Add debt" })).toBeNull();
  });

  it("expandAllOpensEveryGroupThenCollapseAllClosesThem", async () => {
    const user = userEvent.setup();
    const first = renderPanel();
    await user.click(await screen.findByRole("button", { name: /Cash/ }));
    const headers = () =>
      ["Cash", "Investments", "Credit cards", "Loans", "Property"].map((name) =>
        screen.getByRole("button", { name: new RegExp(name) }),
      );

    await user.click(screen.getByRole("button", { name: "Expand all" }));
    for (const header of headers())
      expect(header).toHaveAttribute("aria-expanded", "true");

    await user.click(screen.getByRole("button", { name: "Collapse all" }));
    for (const header of headers())
      expect(header).toHaveAttribute("aria-expanded", "false");
    expect(screen.getByRole("button", { name: "Expand all" })).toBeVisible();
    first.unmount();

    renderPanel();
    await screen.findByRole("button", { name: /Cash/ });
    for (const header of headers())
      expect(header).toHaveAttribute("aria-expanded", "false");
  });

  it("expandAllHiddenWithNoGroups", async () => {
    renderPanel({ ...data, groups: [] });
    expect(await screen.findByText("No accounts yet")).toBeVisible();
    expect(
      screen.queryByRole("button", { name: /Expand all|Collapse all/ }),
    ).toBeNull();
  });

  it("eachOpenGroupEndsWithItsAddButton", async () => {
    const user = userEvent.setup();
    const { open, openAsset } = renderPanel();
    await screen.findByRole("button", { name: /Cash/ });

    await user.click(screen.getByRole("button", { name: "New cash account" }));
    expect(open).toHaveBeenLastCalledWith("cash");
    await user.click(screen.getByRole("button", { name: "New investment" }));
    expect(open).toHaveBeenLastCalledWith("investment");
    await user.click(screen.getByRole("button", { name: "New credit card" }));
    expect(open).toHaveBeenLastCalledWith("debt", { liability: "card" });
    await user.click(screen.getByRole("button", { name: "New loan" }));
    expect(open).toHaveBeenLastCalledWith("debt", { liability: "loan" });
    await user.click(screen.getByRole("button", { name: "New property" }));
    expect(openAsset).toHaveBeenCalledWith({ tab: "home" });

    await user.click(screen.getByRole("button", { name: /Cash/ }));
    expect(
      screen.queryByRole("button", { name: "New cash account" }),
    ).toBeNull();
  });

  it("addButtonsCloseThePhoneSheetFirst", async () => {
    const user = userEvent.setup();
    const calls: string[] = [];
    const onAddStart = vi.fn(() => calls.push("start"));
    const open = vi.fn(() => calls.push("open"));
    const openAsset = vi.fn(() => calls.push("asset"));
    renderPanel(data, "/", open, openAsset, noLines, { onAddStart });
    await screen.findByRole("button", { name: /Cash/ });

    await user.click(screen.getByRole("button", { name: "New account" }));
    await user.click(screen.getByRole("button", { name: "New cash account" }));
    await user.click(screen.getByRole("button", { name: "New property" }));
    expect(calls).toEqual(["start", "open", "start", "open", "start", "asset"]);
  });

  it("hideArrowShowsOnlyWhenTheShellAsksForIt", async () => {
    const user = userEvent.setup();
    const onHide = vi.fn();
    const first = renderPanel();
    await screen.findByRole("button", { name: /Cash/ });
    expect(screen.queryByRole("button", { name: "Hide accounts" })).toBeNull();
    first.unmount();

    renderPanel(data, "/", vi.fn(), vi.fn(), noLines, {
      onHide,
      hideControls: "side-panel",
    });
    const hide = await screen.findByRole("button", { name: "Hide accounts" });
    expect(hide).toHaveAttribute("aria-expanded", "true");
    expect(hide).toHaveAttribute("aria-controls", "side-panel");
    await user.click(hide);
    expect(onHide).toHaveBeenCalledTimes(1);
  });

  it("emptyStateOffersNewAccount", async () => {
    const user = userEvent.setup();
    const { open } = renderPanel({ ...data, groups: [] });
    expect(await screen.findByText("No accounts yet")).toBeVisible();
    await user.click(screen.getByRole("button", { name: "New account" }));
    expect(open).toHaveBeenCalledWith(undefined, { chooseType: "all" });
  });

  it("emptyStateOffersNewAccountWhateverTheSavedTab", async () => {
    localStorage.setItem("accounts-panel-tab", "debts");
    renderPanel({ ...data, groups: [] });
    expect(await screen.findByText("No accounts yet")).toBeVisible();
    expect(screen.getByRole("button", { name: "New account" })).toBeVisible();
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

  it("rowShowsTheServersPercent", async () => {
    const priced = structuredClone(data);
    priced.groups![0].accounts![0].balance = "3100.50";
    renderPanel(priced, "/", vi.fn(), vi.fn(), {
      accounts: [{ accountId: "a1", points: line, percent: "-24.0" }],
      groups: [],
    });
    const link = await screen.findByRole("link", {
      name: "Checking, $3,100.50, down 24.0% in 30 days",
    });
    expect(within(link).getByText("-24.0%")).toBeVisible();
  });

  it("debtDownIsGain", async () => {
    renderPanel(data, "/", vi.fn(), vi.fn(), {
      accounts: [
        { accountId: "a1", points: line, percent: "-33.3" },
        { accountId: "a4", points: line, percent: "-33.3" },
      ],
      groups: [],
    });
    const card = await screen.findByRole("link", { name: /Visa.*down 33.3%/ });
    expect(within(card).getByText("-33.3%")).toHaveClass("text-gain");
    const cash = screen.getByRole("link", { name: /Checking.*down 33.3%/ });
    expect(within(cash).getByText("-33.3%")).toHaveClass("text-debt");
  });

  it("newAccountShowsNoLine", async () => {
    renderPanel(data, "/", vi.fn(), vi.fn(), {
      accounts: [
        { accountId: "a1", points: ["100.00"], percent: undefined },
        { accountId: "a2", points: line, percent: "4.0" },
      ],
      groups: [],
    });
    // Savings' percent appearing proves the sparklines landed.
    const savings = await screen.findByRole("link", { name: /Savings/ });
    expect(await within(savings).findByText("4.0%")).toBeVisible();
    const link = screen.getByRole("link", { name: /Checking/ });
    expect(link.querySelector("svg")).toBeNull();
    expect(within(link).queryByText(/%/)).toBeNull();
  });

  it("groupHeaderShowsItsLine", async () => {
    renderPanel(data, "/", vi.fn(), vi.fn(), {
      accounts: [],
      groups: [{ key: "credit_cards", points: line, percent: "5.0" }],
    });
    const header = await screen.findByRole("button", { name: /Credit cards/ });
    expect(await within(header).findByText("5.0%")).toBeVisible();
    // The name spells the trend out like a row's, not a bare "5.0%".
    expect(header).toHaveAccessibleName(
      "Credit cards, $500, up 5.0% in 30 days",
    );
  });

  it("rowNameKeepsTheBankWithAPercent", async () => {
    const priced = structuredClone(data);
    Object.assign(priced.groups![0].accounts![0], {
      balance: "3100.50",
      institutionName: "First Bank",
    });
    renderPanel(priced, "/", vi.fn(), vi.fn(), {
      accounts: [{ accountId: "a1", points: line, percent: "-24.0" }],
      groups: [],
    });
    expect(
      await screen.findByRole("link", {
        name: "Checking, First Bank, $3,100.50, down 24.0% in 30 days",
      }),
    ).toBeVisible();
  });

  it("sparklinesFailingLeavesBalances", async () => {
    const { fetchMock } = renderPanel(data, "/", vi.fn(), vi.fn(), 500);
    expect(
      await screen.findByRole("link", { name: /Checking/ }),
    ).toHaveTextContent("$100");
    await waitFor(() =>
      expect(fetchMock).toHaveBeenCalledWith(
        expect.stringContaining("/sparklines"),
        expect.anything(),
      ),
    );
    // Let the failed request settle before asserting nothing was drawn.
    await act(async () => {
      await new Promise((r) => setTimeout(r, 0));
    });
    expect(screen.queryByText(/%/)).toBeNull();
  });

  it("panelAndSparklinesShareTheNetWorthKey", async () => {
    const { client, fetchMock } = renderPanel();
    await screen.findByRole("link", { name: /Checking/ });
    const count = () =>
      fetchMock.mock.calls.filter(([u]) => String(u).includes("/sparklines"))
        .length;
    await waitFor(() => expect(count()).toBe(1));
    await client.invalidateQueries({ queryKey: netWorthQueryKey });
    await waitFor(() => expect(count()).toBe(2));
  });
});
