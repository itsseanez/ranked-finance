import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { render, screen } from "@testing-library/react";
import { StrictMode } from "react";
import { createMemoryRouter, Outlet, RouterProvider } from "react-router";
import { afterEach, describe, expect, it, vi } from "vitest";
import { accountsRoute, settingsRoute } from "@/app/router";
import { SidePanelProvider } from "@/app/shell/SidePanel";
import {
  AddAccountContext,
  AddAssetContext,
  LinkBankContext,
} from "@/lib/add-account";
import { connectionHref } from "@/lib/connection-link";

/**
 * Every old Accounts and Settings link, through the app's real `/accounts` and `/settings` routes,
 * under StrictMode (effects run twice) so a `?add=` that opened the pop-up twice would show.
 */
function renderAt(path: string, desktop = true) {
  vi.stubGlobal("matchMedia", (query: string) => ({
    matches: query.includes("min-width") ? desktop : false,
    media: query,
    addEventListener: () => {},
    removeEventListener: () => {},
  }));
  vi.stubGlobal(
    "fetch",
    vi.fn(async (url: string) =>
      Response.json(
        url === "/api/v1/me"
          ? { id: "u1", role: "member" }
          : url === "/api/v1/net-worth"
            ? { total: "0", currency: "USD", groups: [] }
            : url === "/api/v1/connections"
              ? { connections: [], itemsUsed: 0 }
              : [],
      ),
    ),
  );
  const open = vi.fn();
  const router = createMemoryRouter(
    [
      {
        // As in the app: the shell's side panel provider sits inside the router.
        element: (
          <SidePanelProvider>
            <Outlet />
          </SidePanelProvider>
        ),
        children: [
          accountsRoute,
          { path: "/accounts/:id", element: <p>Account detail</p> },
          settingsRoute,
        ],
      },
    ],
    { initialEntries: [path] },
  );
  render(
    <StrictMode>
      <QueryClientProvider client={new QueryClient()}>
        <AddAccountContext.Provider value={open}>
          <LinkBankContext.Provider
            value={{ start: vi.fn(), busy: false, error: null }}
          >
            <AddAssetContext.Provider value={vi.fn()}>
              <RouterProvider router={router} />
            </AddAssetContext.Provider>
          </LinkBankContext.Provider>
        </AddAccountContext.Provider>
      </QueryClientProvider>
    </StrictMode>,
  );
  const where = () =>
    router.state.location.pathname +
    router.state.location.search +
    router.state.location.hash;
  return { open, router, where };
}

const settingsAccounts = () =>
  screen.findByRole("heading", { level: 1, name: "Accounts" });
const settingsInstitutions = () =>
  screen.findByRole("heading", { level: 1, name: "Institutions" });

afterEach(() => {
  vi.unstubAllGlobals();
});

describe("old accounts and settings links", () => {
  it("accountsGoesToSettingsAccounts", async () => {
    const { open, router, where } = renderAt("/accounts");

    await settingsAccounts();
    expect(where()).toBe("/settings/accounts");
    expect(router.state.historyAction).toBe("REPLACE");
    expect(open).not.toHaveBeenCalled();
  });

  it("accountsTypeGoesToSettingsAccounts", async () => {
    const { where } = renderAt("/accounts?type=loans");

    await settingsAccounts();
    expect(where()).toBe("/settings/accounts");
  });

  it("accountsAddOpensThePopUpOnceThenSettingsAccounts", async () => {
    const { open, where } = renderAt("/accounts?add=cash&type=loans");

    await settingsAccounts();
    await vi.waitFor(() => expect(where()).toBe("/settings/accounts"));
    expect(open).toHaveBeenCalledTimes(1);
    expect(open).toHaveBeenCalledWith("cash");
  });

  it("unknownAddIsDroppedWithoutOpening", async () => {
    const { open, where } = renderAt("/accounts?add=bogus");

    await settingsAccounts();
    await vi.waitFor(() => expect(where()).toBe("/settings/accounts"));
    expect(open).not.toHaveBeenCalled();
  });

  it("accountParamGoesToAccountDetail", async () => {
    const { router, where } = renderAt("/accounts?account=a2");

    expect(await screen.findByText("Account detail")).toBeInTheDocument();
    expect(where()).toBe("/accounts/a2");
    expect(router.state.historyAction).toBe("REPLACE");
  });

  it("viewBankGoesToInstitutions", async () => {
    const { where } = renderAt("/accounts?view=bank");

    await settingsInstitutions();
    expect(where()).toBe("/settings/institutions");
  });

  it("accountsConnectionHashGoesToInstitutions", async () => {
    const { where } = renderAt("/accounts#connection-c1");

    await settingsInstitutions();
    expect(where()).toBe("/settings/institutions#connection-c1");
  });

  it("settingsGoesToSettingsAccountsOnDesktop", async () => {
    const { router, where } = renderAt("/settings");

    await settingsAccounts();
    expect(where()).toBe("/settings/accounts");
    expect(router.state.historyAction).toBe("REPLACE");
  });

  it("settingsAddOpensThePopUpOnce", async () => {
    const { open, where } = renderAt("/settings?add=debt");

    await settingsAccounts();
    await vi.waitFor(() => expect(where()).toBe("/settings/accounts"));
    expect(open).toHaveBeenCalledTimes(1);
    expect(open).toHaveBeenCalledWith("debt");
  });

  it("settingsAddOpensThePopUpOnceOnAPhone", async () => {
    const { open, where } = renderAt("/settings?add=investment", false);

    await settingsAccounts();
    await vi.waitFor(() => expect(where()).toBe("/settings/accounts"));
    expect(open).toHaveBeenCalledTimes(1);
    expect(open).toHaveBeenCalledWith("investment");
  });

  it("settingsConnectionHashGoesToInstitutions", async () => {
    const { where } = renderAt("/settings#connection-c1");

    await settingsInstitutions();
    expect(where()).toBe("/settings/institutions#connection-c1");
  });

  it("settingsConnectionHashGoesToInstitutionsOnAPhone", async () => {
    const { where } = renderAt("/settings#connection-c1", false);

    await settingsInstitutions();
    expect(where()).toBe("/settings/institutions#connection-c1");
  });

  it("settingsInstitutionsHashKeepsItsHash", async () => {
    const { where } = renderAt("/settings#institutions");

    await settingsInstitutions();
    expect(where()).toBe("/settings/institutions#institutions");
  });

  it("rankWarningLinkLandsOnItsInstitution", async () => {
    expect(connectionHref("c1")).toBe("/settings/institutions#connection-c1");

    const { where } = renderAt(connectionHref("c1"));

    await settingsInstitutions();
    expect(where()).toBe("/settings/institutions#connection-c1");
  });
});
