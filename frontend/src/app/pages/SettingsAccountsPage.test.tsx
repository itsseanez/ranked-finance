import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { render, screen, waitFor, within } from "@testing-library/react";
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
  { id: "a2", name: "Car loan", kind: "debt", hidden: false },
  { id: "a3", name: "Old savings", kind: "cash", hidden: true },
  { id: "a4", name: "Closed card", kind: "debt", closedOn: "2026-10-01" },
];

function renderPage(
  overrides: { netWorth?: unknown; accounts?: unknown } = {},
  { role = "member", path = "/settings/accounts" } = {},
) {
  const fetchMock = vi.fn(async (url: string, init?: RequestInit) => {
    if (init?.method === "DELETE") return new Response(null, { status: 204 });
    if (init?.method === "PATCH") return Response.json({});
    return Response.json(
      url === "/api/v1/me"
        ? { id: "u1", role }
        : url === "/api/v1/net-worth"
          ? (overrides.netWorth ?? netWorth)
          : url === "/api/v1/accounts"
            ? (overrides.accounts ?? accounts)
            : [],
    );
  });
  vi.stubGlobal("fetch", fetchMock);
  const open = vi.fn();
  const router = createMemoryRouter(
    [
      { path: "/settings/accounts", element: <SettingsAccountsPage /> },
      { path: "/accounts/:id", element: <p>Account detail</p> },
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
  const calls = (method: string) =>
    fetchMock.mock.calls.filter(([, init]) => init?.method === method);
  return { open, router, calls };
}

afterEach(() => {
  vi.unstubAllGlobals();
});

describe("SettingsAccountsPage", () => {
  it("anAddLinkOpensThePopUpForAMember", async () => {
    const { open, router } = renderPage(
      {},
      { path: "/settings/accounts?add=cash" },
    );
    await vi.waitFor(() => expect(open).toHaveBeenCalledWith("cash"));
    expect(router.state.location.search).toBe("");
  });

  it("anAddLinkOpensNothingForAGuest", async () => {
    const { open, router } = renderPage(
      {},
      { role: "guest", path: "/settings/accounts?add=cash" },
    );
    await vi.waitFor(() => expect(router.state.location.search).toBe(""));
    expect(open).not.toHaveBeenCalled();
    expect(
      screen.queryByRole("button", { name: "Connect an account" }),
    ).not.toBeInTheDocument();
  });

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

  it("openAccountRowMenuListsItsActions", async () => {
    const user = userEvent.setup();
    renderPage();
    const cash = await screen.findByRole("region", { name: "Cash" });
    await user.click(
      await within(cash).findByRole("button", {
        name: "More actions for Checking",
      }),
    );
    expect(
      screen.getAllByRole("menuitem").map((item) => item.textContent),
    ).toEqual(["Rename", "Edit details", "Hide", "Mark closed", "Delete"]);
  });

  it("closedAccountMenuOffersReopenAndDelete", async () => {
    const user = userEvent.setup();
    renderPage();
    const hidden = await screen.findByRole("region", {
      name: "Hidden and closed",
    });
    await user.click(
      within(hidden).getByRole("button", { name: /Hidden and closed/ }),
    );
    await user.click(
      await within(hidden).findByRole("button", {
        name: "More actions for Closed card",
      }),
    );
    expect(
      screen.getAllByRole("menuitem").map((item) => item.textContent),
    ).toEqual(["Reopen", "Delete"]);
  });

  it("renameFromARowSavesAndStaysOnSettings", async () => {
    const user = userEvent.setup();
    const { calls, router } = renderPage();
    const cash = await screen.findByRole("region", { name: "Cash" });
    await user.click(
      await within(cash).findByRole("button", {
        name: "More actions for Checking",
      }),
    );
    await user.click(screen.getByRole("menuitem", { name: "Rename" }));
    const dialog = await screen.findByRole("dialog");
    const input = within(dialog).getByRole("textbox");
    await user.clear(input);
    await user.type(input, "Main checking");
    await user.click(within(dialog).getByRole("button", { name: "Save" }));

    await waitFor(() => expect(calls("PATCH")).toHaveLength(1));
    const [url, init] = calls("PATCH")[0];
    expect(url).toBe("/api/v1/accounts/a1");
    expect(JSON.parse(String(init?.body))).toMatchObject({
      name: "Main checking",
    });
    expect(router.state.location.pathname).toBe("/settings/accounts");
  });

  it("hideFromARowSendsTheUpdate", async () => {
    const user = userEvent.setup();
    const { calls } = renderPage();
    const cash = await screen.findByRole("region", { name: "Cash" });
    await user.click(
      await within(cash).findByRole("button", {
        name: "More actions for Checking",
      }),
    );
    await user.click(screen.getByRole("menuitem", { name: "Hide" }));

    await waitFor(() => expect(calls("PATCH")).toHaveLength(1));
    expect(calls("PATCH")[0][0]).toBe("/api/v1/accounts/a1");
    expect(JSON.parse(String(calls("PATCH")[0][1]?.body))).toEqual({
      hidden: true,
    });
  });

  it("unhideFromHiddenAndClosedSendsTheUpdate", async () => {
    const user = userEvent.setup();
    const { calls } = renderPage();
    const hidden = await screen.findByRole("region", {
      name: "Hidden and closed",
    });
    await user.click(
      within(hidden).getByRole("button", { name: /Hidden and closed/ }),
    );
    await user.click(
      await within(hidden).findByRole("button", {
        name: "More actions for Old savings",
      }),
    );
    await user.click(screen.getByRole("menuitem", { name: "Unhide" }));

    await waitFor(() => expect(calls("PATCH")).toHaveLength(1));
    expect(calls("PATCH")[0][0]).toBe("/api/v1/accounts/a3");
    expect(JSON.parse(String(calls("PATCH")[0][1]?.body))).toEqual({
      hidden: false,
    });
  });

  it("deleteFromARowStaysOnSettings", async () => {
    const user = userEvent.setup();
    const { calls, router } = renderPage();
    const loans = await screen.findByRole("region", { name: "Loans" });
    await user.click(
      await within(loans).findByRole("button", {
        name: "More actions for Car loan",
      }),
    );
    await user.click(screen.getByRole("menuitem", { name: "Delete" }));
    const dialog = await screen.findByRole("dialog");
    await user.type(within(dialog).getByLabelText(/Type/), "Car loan");
    await user.click(
      within(dialog).getByRole("button", { name: "Delete permanently" }),
    );

    await waitFor(() => expect(calls("DELETE")).toHaveLength(1));
    expect(calls("DELETE")[0][0]).toBe("/api/v1/accounts/a2");
    expect(router.state.location.pathname).toBe("/settings/accounts");
  });

  it("clickingTheRowStillOpensAccountDetail", async () => {
    const user = userEvent.setup();
    const { router } = renderPage();
    const cash = await screen.findByRole("region", { name: "Cash" });
    await user.click(within(cash).getByRole("link", { name: /Checking/ }));
    expect(router.state.location.pathname).toBe("/accounts/a1");
  });

  it("theMenuButtonIsNotInsideTheRowLink", async () => {
    renderPage();
    const cash = await screen.findByRole("region", { name: "Cash" });
    const link = within(cash).getByRole("link", { name: /Checking/ });
    expect(
      within(link).queryByRole("button", { name: /More actions/ }),
    ).not.toBeInTheDocument();
  });
});
