import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { createMemoryRouter, RouterProvider } from "react-router";
import { afterEach, describe, expect, it, vi } from "vitest";
import { AccountsPage } from "@/app/pages/AccountsPage";
import { AddAccountContext } from "@/lib/add-account";

const netWorth = {
  total: "300.00",
  currency: "USD",
  groups: [
    {
      key: "cash",
      total: "300.00",
      accountCount: 1,
      accounts: [
        { id: "a1", name: "Checking", kind: "cash", balance: "300.00" },
      ],
    },
  ],
};

function renderAt(path: string, accounts: unknown[] = []) {
  vi.stubGlobal(
    "fetch",
    vi.fn(async (url: string) =>
      Response.json(
        url === "/api/v1/accounts"
          ? accounts
          : url === "/api/v1/net-worth"
            ? netWorth
            : [],
      ),
    ),
  );
  const open = vi.fn();
  const router = createMemoryRouter(
    [{ path: "/accounts", element: <AccountsPage /> }],
    { initialEntries: [path] },
  );
  render(
    <QueryClientProvider client={new QueryClient()}>
      <AddAccountContext.Provider value={open}>
        <RouterProvider router={router} />
      </AddAccountContext.Provider>
    </QueryClientProvider>,
  );
  return { open, router };
}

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

  it("addParamOpensThePopUpOnce", async () => {
    const { open, router } = renderAt("/accounts?add=investment");

    await screen.findByRole("button", { name: "Connect an account" });

    expect(open).toHaveBeenCalledTimes(1);
    expect(open).toHaveBeenCalledWith("investment");
    expect(router.state.location.search).toBe("");
  });

  it("unknownAddParamIsRemovedWithoutOpening", async () => {
    const { open, router } = renderAt("/accounts?add=bogus");

    await screen.findByRole("button", { name: "Connect an account" });

    expect(open).not.toHaveBeenCalled();
    expect(router.state.location.search).toBe("");
  });

  it("accountParamFocusesThatAccount", async () => {
    renderAt("/accounts?account=a2", [
      {
        id: "a1",
        name: "Checking",
        kind: "cash",
        source: "manual",
        institutionName: "Ally",
        balance: "100.00",
        currency: "USD",
      },
      {
        id: "a2",
        name: "Savings",
        kind: "cash",
        source: "manual",
        institutionName: "Ally",
        balance: "200.00",
        currency: "USD",
      },
    ]);

    const savings = await screen.findByRole("link", { name: "Savings" });

    await waitFor(() => expect(savings).toHaveFocus());
  });

  it("showsAccountsByTypeFirstAndSwitchesToByBank", async () => {
    const user = userEvent.setup();
    const { router } = renderAt("/accounts", [
      {
        id: "a1",
        name: "Checking",
        kind: "cash",
        source: "manual",
        institutionName: "Ally",
        balance: "300.00",
        currency: "USD",
      },
    ]);

    expect(
      await screen.findByRole("button", { name: "Add a cash account" }),
    ).toBeInTheDocument();

    await user.click(screen.getByRole("radio", { name: "By bank" }));

    expect(router.state.location.search).toBe("?view=bank");
    expect(
      screen.queryByRole("button", { name: "Add a cash account" }),
    ).not.toBeInTheDocument();
    expect(
      await screen.findByRole("link", { name: "Checking" }),
    ).toBeInTheDocument();
  });

  it("addParamKeepsTheView", async () => {
    const { router } = renderAt("/accounts?view=bank&add=cash");

    await screen.findByRole("button", { name: "Connect an account" });

    expect(router.state.location.search).toBe("?view=bank");
  });
});
