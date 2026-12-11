import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { createMemoryRouter, RouterProvider } from "react-router";
import { afterEach, describe, expect, it, vi } from "vitest";
import { AccountsPage } from "@/app/pages/AccountsPage";
import { AddAccountContext } from "@/lib/add-account";

function renderAt(path: string, accounts: unknown[] = []) {
  vi.stubGlobal(
    "fetch",
    vi.fn(async (url: string) =>
      Response.json(url === "/api/v1/accounts" ? accounts : []),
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
});
