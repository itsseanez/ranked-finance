import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { render, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { createMemoryRouter, RouterProvider } from "react-router";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { SettingsInstitutionsPage } from "@/app/pages/SettingsInstitutionsPage";
import { AddAccountProvider } from "@/app/add-account/AddAccountProvider";
import { errorMessages } from "@/lib/errors";
import { meQueryKey } from "@/lib/me";

// Link itself isn't under test: it never really opens.
vi.mock("react-plaid-link", () => ({
  usePlaidLink: () => ({ open: vi.fn(), ready: false, error: null }),
}));

let linkTokenPosts = 0;
let linkTokenBody: unknown = undefined;
let linkTokenStatus = 200;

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
  plaidConfigured: true,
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
  vi.stubGlobal(
    "fetch",
    vi.fn(async (url: string, init: RequestInit = {}) => {
      if (url === "/api/v1/connections/link-token" && init.method === "POST") {
        linkTokenPosts += 1;
        linkTokenBody = init.body ? JSON.parse(String(init.body)) : undefined;
        return linkTokenStatus === 200
          ? Response.json({ linkToken: "t" })
          : new Response("{}", { status: linkTokenStatus });
      }
      if (url === "/api/v1/accounts" && overrides.accounts === "fail")
        return Response.json({ error: "internal_error" }, { status: 500 });
      return Response.json(
        url === "/api/v1/me"
          ? { id: "u1", role: "member" }
          : url === "/api/v1/connections"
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
      client={(() => {
        const client = new QueryClient({
          defaultOptions: { queries: { retry: false } },
        });
        client.setQueryData(meQueryKey, { id: "u1", role: "member" });
        return client;
      })()}
    >
      <AddAccountProvider>
        <RouterProvider router={router} />
      </AddAccountProvider>
    </QueryClientProvider>,
  );
  return { router };
}

beforeEach(() => {
  linkTokenPosts = 0;
  linkTokenBody = undefined;
  linkTokenStatus = 200;
  document.cookie = "XSRF-TOKEN=test-token";
});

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
    expect(await screen.findByText(/^No accounts$/)).toBeInTheDocument();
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
      within(section).queryByText(/^No accounts$/),
    ).not.toBeInTheDocument();
  });

  it("linkABankShowsWithBanksAndWithNone", async () => {
    renderAt("/settings/institutions");
    await screen.findByText("Chase");
    expect(screen.getByRole("button", { name: "Link a bank" })).toBeEnabled();
    expect(
      screen.queryByRole("button", { name: "Connect an account" }),
    ).not.toBeInTheDocument();
  });

  it("noConnectionsKeepsTheLineAndLinkABank", async () => {
    renderAt("/settings/institutions", {
      connections: { connections: [], itemsUsed: 0, plaidConfigured: true },
      accounts: [],
    });

    expect(await screen.findByText("No banks linked yet.")).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Link a bank" })).toBeEnabled();
    expect(
      screen.queryByRole("button", { name: "Connect an account" }),
    ).not.toBeInTheDocument();
  });

  it("linkABankGoesStraightToPlaid", async () => {
    renderAt("/settings/institutions");

    await userEvent.click(
      await screen.findByRole("button", { name: "Link a bank" }),
    );

    await vi.waitFor(() => expect(linkTokenPosts).toBe(1));
    expect(
      screen.queryByText("How would you like to add it?"),
    ).not.toBeInTheDocument();
    expect(screen.queryByRole("dialog")).not.toBeInTheDocument();
    await vi.waitFor(() =>
      expect(
        screen.getByRole("button", { name: "Link a bank" }),
      ).toBeDisabled(),
    );
  });

  it("linkABankCanKeepTheNewBankPrivate", async () => {
    renderAt("/settings/institutions");

    await userEvent.click(
      await screen.findByRole("checkbox", {
        name: "Keep this account private",
      }),
    );
    await userEvent.click(screen.getByRole("button", { name: "Link a bank" }));

    await vi.waitFor(() => expect(linkTokenPosts).toBe(1));
    expect(linkTokenBody).toEqual({ visibility: "private" });
  });

  it("linkErrorShowsOnThePageNotInThePopUp", async () => {
    linkTokenStatus = 503;
    renderAt("/settings/institutions");

    await userEvent.click(
      await screen.findByRole("button", { name: "Link a bank" }),
    );

    expect(await screen.findByRole("alert")).toBeInTheDocument();
    expect(screen.queryByRole("dialog")).not.toBeInTheDocument();
    await vi.waitFor(() =>
      expect(screen.getByRole("button", { name: "Link a bank" })).toBeEnabled(),
    );
  });

  it("linkABankDisabledWhenPlaidIsNotSetUp", async () => {
    renderAt("/settings/institutions", {
      connections: { connections: [], itemsUsed: 0, plaidConfigured: false },
      accounts: [],
    });

    const button = await screen.findByRole("button", { name: "Link a bank" });
    expect(
      await screen.findByText(errorMessages.provider_not_configured),
    ).toBeVisible();
    expect(button).toBeDisabled();
    await userEvent.click(button);
    expect(linkTokenPosts).toBe(0);
  });

  it("linkABankDisabledAtTheItemLimit", async () => {
    renderAt("/settings/institutions", {
      connections: { ...connections, itemsUsed: 10, itemLimit: 10 },
    });

    const button = await screen.findByRole("button", { name: "Link a bank" });
    expect(
      await screen.findByText(errorMessages.connection_limit_reached),
    ).toBeVisible();
    expect(button).toBeDisabled();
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
