import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { render, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { createMemoryRouter, RouterProvider } from "react-router";
import { afterEach, describe, expect, it, vi } from "vitest";
import { SettingsInstitutionsPage } from "@/app/pages/SettingsInstitutionsPage";
import { AddAccountContext } from "@/lib/add-account";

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

type Overrides = { connections?: unknown; accounts?: unknown | "fail" };

function renderAt(path: string, overrides: Overrides = {}) {
  const open = vi.fn();
  vi.stubGlobal(
    "fetch",
    vi.fn(async (url: string) => {
      if (url === "/api/v1/accounts" && overrides.accounts === "fail")
        return Response.json({ error: "internal_error" }, { status: 500 });
      return Response.json(
        url === "/api/v1/connections"
          ? (overrides.connections ?? connections)
          : url === "/api/v1/accounts"
            ? (overrides.accounts ?? accounts)
            : [],
      );
    }),
  );
  const router = createMemoryRouter(
    [
      {
        path: "/settings/institutions",
        element: <SettingsInstitutionsPage />,
      },
    ],
    { initialEntries: [path] },
  );
  render(
    <QueryClientProvider
      client={
        new QueryClient({ defaultOptions: { queries: { retry: false } } })
      }
    >
      <AddAccountContext.Provider value={open}>
        <RouterProvider router={router} />
      </AddAccountContext.Provider>
    </QueryClientProvider>,
  );
  return { router, open };
}

afterEach(() => {
  vi.unstubAllGlobals();
});

describe("SettingsInstitutionsPage", () => {
  it("institutionsKeepsReconnectAndErrors", async () => {
    renderAt("/settings/institutions");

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
    renderAt("/settings/institutions");

    expect(await screen.findByText("Ally")).toBeInTheDocument();
    expect(
      await screen.findByText(/No accounts in your home currency yet/i),
    ).toBeInTheDocument();
  });

  it("cardsStillRenderWhenTheAccountsFail", async () => {
    renderAt("/settings/institutions", { accounts: "fail" });

    const section = await screen.findByRole("region", {
      name: "Institutions",
    });
    const chase = (await within(section).findByText("Chase")).closest(
      "section",
    ) as HTMLElement;
    expect(
      within(chase).getAllByRole("button", { name: "Reconnect" }).length,
    ).toBeGreaterThan(0);
    expect(
      within(section).getAllByText(/Couldn't load the accounts/i).length,
    ).toBeGreaterThan(0);
    expect(
      within(section).queryByText(/No accounts in your home currency yet/i),
    ).not.toBeInTheDocument();
  });

  it("noConnectionsShowsAConnectPrompt", async () => {
    const { open } = renderAt("/settings/institutions", {
      connections: { connections: [], itemsUsed: 0 },
      accounts: [],
    });

    expect(await screen.findByText("No banks linked yet.")).toBeInTheDocument();
    await userEvent.click(
      screen.getByRole("button", { name: "Connect an account" }),
    );
    expect(open).toHaveBeenCalled();
  });

  it("connectionAnchorFocusesItsCard", async () => {
    const scrollIntoView = vi.fn();
    Element.prototype.scrollIntoView = scrollIntoView;
    renderAt("/settings/institutions#connection-c1");

    const chase = (await screen.findByText("Chase")).closest(
      "section",
    ) as HTMLElement;
    await vi.waitFor(() => expect(chase).toHaveFocus());
    expect(scrollIntoView).toHaveBeenCalled();
    // jsdom has no scrollIntoView; take the stand-in away again.
    delete (Element.prototype as Partial<Element>).scrollIntoView;
  });
});
