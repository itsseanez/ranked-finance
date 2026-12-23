import { render, screen, waitFor, within } from "@testing-library/react";
import { createMemoryRouter } from "react-router";
import { afterEach, describe, expect, it, vi } from "vitest";
import { AppProviders } from "@/app/App";
import { routes } from "@/app/router";
import { createSessionQueryClient } from "@/features/auth/session";

const responses: Record<string, () => Response> = {
  "/api/v1/me": () =>
    Response.json({
      id: "1",
      displayName: "Owner",
      email: "owner@example.com",
      household: { id: "h1", name: "Owner's household" },
      role: "admin",
      households: [{ id: "h1", name: "Owner's household", role: "admin" }],
    }),
  "/api/v1/accounts": () => Response.json([]),
  "/api/v1/connections": () => Response.json([]),
};

function renderAt(path: string) {
  vi.stubGlobal("matchMedia", (query: string) => ({
    matches: true,
    media: query,
    addEventListener: () => {},
    removeEventListener: () => {},
  }));
  vi.stubGlobal(
    "fetch",
    vi.fn(async (input: string) => {
      const respond = responses[input.split("?")[0]];
      // Pages behind the shell may ask for more; an empty list keeps them quiet.
      return respond ? respond() : Response.json([]);
    }),
  );
  const router = createMemoryRouter(routes, { initialEntries: [path] });
  const queryClient = createSessionQueryClient(
    (to) => void router.navigate(to, { replace: true }),
    () => router.state.location.pathname + router.state.location.search,
  );
  render(<AppProviders router={router} queryClient={queryClient} />);
  return router;
}

afterEach(() => {
  vi.unstubAllGlobals();
});

describe("accounts and settings routes", () => {
  it("settingsAddOpensThePopUpOnSettingsAccounts", async () => {
    const router = renderAt("/settings?add=debt");

    await screen.findByRole("heading", { level: 1, name: "Accounts" });
    // The kind survived the redirect: the pop-up opened on Liabilities, then the param was removed.
    const dialog = await screen.findByRole("dialog", {
      name: "How would you like to add it?",
    });
    expect(dialog).toHaveTextContent("Add a liability");
    await waitFor(() =>
      expect(
        router.state.location.pathname + router.state.location.search,
      ).toBe("/settings/accounts"),
    );
  });

  it("settingsHashGoesToInstitutions", async () => {
    const router = renderAt("/settings#connection-c1");

    await screen.findByRole("heading", { level: 1, name: "Institutions" });
    expect(router.state.location.pathname).toBe("/settings/institutions");
    expect(router.state.location.hash).toBe("#connection-c1");
  });

  it("settingsShowsSettingsAccounts", async () => {
    const router = renderAt("/settings");

    expect(
      await screen.findByRole("heading", { level: 1, name: "Accounts" }),
    ).toBeInTheDocument();
    expect(router.state.location.pathname).toBe("/settings/accounts");
  });

  it("accountsGoesToSettingsAccounts", async () => {
    const router = renderAt("/accounts");

    expect(
      await screen.findByRole("heading", { level: 1, name: "Accounts" }),
    ).toBeInTheDocument();
    expect(router.state.location.pathname).toBe("/settings/accounts");
  });

  it("reportsIsInTheNavBetweenPlanAndMoney", async () => {
    renderAt("/");

    await screen.findByRole("heading", { name: "Home" });
    const nav = screen.getAllByRole("navigation")[0];
    const links = within(nav).getAllByRole("link");
    expect(links.map((l) => l.textContent)).toEqual([
      "Home",
      "Plan",
      "Reports",
      "Money",
      "Ranks",
    ]);
    expect(links[2]).toHaveAttribute("href", "/reports");
  });
});
