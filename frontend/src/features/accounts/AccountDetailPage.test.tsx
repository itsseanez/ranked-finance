import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { createMemoryRouter, RouterProvider } from "react-router";
import { afterEach, describe, expect, it, vi } from "vitest";
import { AccountDetailPage } from "@/features/accounts/AccountDetailPage";

function renderAt(entries: string[]) {
  // The account never loads: Back is on the loading screen too, and that's all these tests need.
  vi.stubGlobal(
    "fetch",
    vi.fn(() => new Promise(() => {})),
  );
  const router = createMemoryRouter(
    [
      { path: "/", element: <p>Home page</p> },
      { path: "/ranks", element: <p>Ranks page</p> },
      { path: "/accounts/:id", element: <AccountDetailPage /> },
    ],
    { initialEntries: entries, initialIndex: entries.length - 1 },
  );
  render(
    <QueryClientProvider client={new QueryClient()}>
      <RouterProvider router={router} />
    </QueryClientProvider>,
  );
  return router;
}

afterEach(() => {
  vi.unstubAllGlobals();
});

describe("AccountDetailPage", () => {
  it("backReturnsToThePreviousPage", async () => {
    renderAt(["/ranks", "/accounts/a1"]);

    await userEvent.click(screen.getByRole("link", { name: "Back" }));

    expect(await screen.findByText("Ranks page")).toBeInTheDocument();
  });

  it("backWithNoPreviousPageGoesHome", async () => {
    renderAt(["/accounts/a1"]);

    await userEvent.click(screen.getByRole("link", { name: "Back" }));

    expect(await screen.findByText("Home page")).toBeInTheDocument();
  });
});
