import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { createMemoryRouter, RouterProvider } from "react-router";
import { afterEach, describe, expect, it, vi } from "vitest";
import { AccountsPage } from "@/app/pages/AccountsPage";
import { AddAccountContext } from "@/lib/add-account";

function renderAt(path: string) {
  vi.stubGlobal(
    "fetch",
    vi.fn(async () => Response.json([])),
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
});
