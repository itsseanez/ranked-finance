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
  it("settingsAddRedirects", async () => {
    const router = renderAt("/settings?add=debt");

    await screen.findByRole("heading", { name: /Accounts/ });
    expect(router.state.location.pathname).toBe("/accounts");
    // The kind survived the redirect: the pop-up opened on Liabilities, then the param was removed.
    expect(
      await screen.findByRole("dialog", { name: "Add a liability" }),
    ).toBeInTheDocument();
    await waitFor(() => expect(router.state.location.search).toBe(""));
  });

  it("settingsHashRedirects", async () => {
    const router = renderAt("/settings#connection-c1");

    await screen.findByRole("heading", { name: /Accounts/ });
    expect(router.state.location.pathname).toBe("/accounts");
    expect(router.state.location.hash).toBe("#connection-c1");
  });

  it("settingsShowsTheSettingsPage", async () => {
    renderAt("/settings");

    expect(
      await screen.findByRole("heading", { name: "Settings" }),
    ).toBeInTheDocument();
    expect(screen.getByRole("link", { name: "Accounts page" })).toHaveAttribute(
      "href",
      "/accounts",
    );
  });

  it("accountsIsInTheNav", async () => {
    renderAt("/");

    await screen.findByRole("heading", { name: "Home" });
    const nav = screen.getAllByRole("navigation")[0];
    const links = within(nav).getAllByRole("link");
    expect(links.map((l) => l.textContent)).toEqual([
      "Home",
      "Plan",
      "Money",
      "Accounts",
      "Ranks",
    ]);
    expect(links[3]).toHaveAttribute("href", "/accounts");
  });

  it("accountsShowsTheAccountsPage", async () => {
    renderAt("/accounts");

    expect(
      await screen.findByRole("heading", { name: /Accounts/ }),
    ).toBeInTheDocument();
  });
});
