import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { createMemoryRouter, RouterProvider } from "react-router";
import { afterEach, describe, expect, it, vi } from "vitest";
import type { Account } from "@/features/accounts/api";
import { AccountDetailPage } from "@/features/accounts/AccountDetailPage";

const baseAccount: Account = {
  id: "a1",
  source: "manual",
  name: "Roth IRA",
  kind: "retirement",
  currency: "USD",
  balance: "8950.00",
  balanceAsOf: "2026-11-28",
  updateReminder: "monthly",
  hidden: false,
  needsUpdate: false,
  canDelete: true,
};

function renderAt(entries: string[], account?: Partial<Account>) {
  // Without an account, nothing loads: Back is on the loading screen too, and that's all most
  // tests need. With one, its own request answers and the rest return empty.
  vi.stubGlobal(
    "fetch",
    vi.fn((input: string) => {
      if (!account) return new Promise(() => {});
      if (String(input).endsWith("/api/v1/accounts/a1"))
        return Promise.resolve(Response.json({ ...baseAccount, ...account }));
      return Promise.resolve(Response.json({}));
    }),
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

  it("detailHasTheAccountMenu", async () => {
    renderAt(["/accounts/a1"], {});

    await userEvent.click(
      await screen.findByRole("button", { name: "More actions for Roth IRA" }),
    );

    expect(
      await screen.findByRole("menuitem", { name: "Rename" }),
    ).toBeInTheDocument();
  });

  it("manualAccountShowsTheBalanceField", async () => {
    renderAt(["/accounts/a1"], {});

    expect(await screen.findByLabelText(/Balance today/)).toBeInTheDocument();
  });

  it("duplicateQuestionIsOnDetail", async () => {
    renderAt(["/accounts/a1"], {
      source: "provider",
      possibleDuplicate: { id: "m1", name: "Old Roth" },
    });

    expect(
      await screen.findByText("Is this the same as Old Roth?"),
    ).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Yes" })).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "No" })).toBeInTheDocument();
  });

  it("noAccountSettingsLink", async () => {
    renderAt(["/accounts/a1"], {});
    await screen.findByRole("button", { name: "More actions for Roth IRA" });

    expect(
      screen
        .queryAllByRole("link")
        .filter((l) =>
          l.getAttribute("href")?.startsWith("/accounts?account="),
        ),
    ).toHaveLength(0);
  });
});
