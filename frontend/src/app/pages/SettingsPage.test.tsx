import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { render, screen, within } from "@testing-library/react";
import { createMemoryRouter, RouterProvider } from "react-router";
import { afterEach, describe, expect, it, vi } from "vitest";
import { SettingsRoute } from "@/app/pages/SettingsRoute";
import { connectionHref } from "@/lib/connection-link";

const connections = {
  connections: [
    {
      id: "c1",
      provider: "plaid",
      institutionName: "Chase",
      status: "needs_reconnect",
    },
    { id: "c2", provider: "plaid", institutionName: "Ally", status: "active" },
  ],
  itemsUsed: 2,
  itemLimit: 10,
};

const accounts = [
  {
    id: "a1",
    name: "Total Checking",
    kind: "cash",
    source: "plaid",
    institutionName: "Chase",
    connectionId: "c1",
    balance: "300.00",
    currency: "USD",
  },
];

function renderAt(path: string) {
  vi.stubGlobal(
    "fetch",
    vi.fn(async (url: string) =>
      Response.json(
        url === "/api/v1/connections"
          ? connections
          : url === "/api/v1/accounts"
            ? accounts
            : [],
      ),
    ),
  );
  const router = createMemoryRouter(
    [{ path: "/settings", element: <SettingsRoute /> }],
    { initialEntries: [path] },
  );
  render(
    <QueryClientProvider client={new QueryClient()}>
      <RouterProvider router={router} />
    </QueryClientProvider>,
  );
  return { router };
}

afterEach(() => {
  vi.unstubAllGlobals();
});

describe("SettingsPage institutions", () => {
  it("settingsListsEachBankLogin", async () => {
    renderAt("/settings");

    const section = await screen.findByRole("region", {
      name: "Institutions",
    });
    expect(await within(section).findByText("Chase")).toBeInTheDocument();
    expect(within(section).getByText("Ally")).toBeInTheDocument();
    const card = (name: string) =>
      within(section).getByText(name).closest("section") as HTMLElement;
    expect(
      within(card("Chase")).getAllByRole("button", { name: "Reconnect" })
        .length,
    ).toBeGreaterThan(0);
    expect(
      within(card("Ally")).queryByRole("button", { name: "Reconnect" }),
    ).not.toBeInTheDocument();
    const link = await within(section).findByRole("link", {
      name: /Total Checking/,
    });
    expect(link).toHaveAttribute("href", "/accounts/a1");
    expect(link).toHaveTextContent("$300");
  });

  it("connectionWithNoAccountsStillHasACard", async () => {
    renderAt("/settings");

    expect(await screen.findByText("Ally")).toBeInTheDocument();
    expect(
      await screen.findByText(/No accounts in your home currency yet/i),
    ).toBeInTheDocument();
  });

  it("connectionHrefPointsAtSettings", () => {
    expect(connectionHref("c1")).toBe("/settings#connection-c1");
  });

  it("settingsAnchorStaysOnSettings", async () => {
    const { router } = renderAt("/settings#connection-c1");

    expect(
      await screen.findByRole("heading", { name: "Settings" }),
    ).toBeInTheDocument();
    expect(router.state.location.pathname).toBe("/settings");
  });
});
