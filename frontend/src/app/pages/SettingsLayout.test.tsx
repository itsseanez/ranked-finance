import { render, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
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
  "/api/v1/net-worth": () =>
    Response.json({ total: "0", currency: "USD", groups: [] }),
  "/api/v1/connections": () => Response.json({ connections: [], itemsUsed: 0 }),
};

/** The whole app at `path`, at desktop width unless `desktop` is false. */
function renderAt(path: string, desktop = true) {
  vi.stubGlobal("matchMedia", (query: string) => ({
    matches: query.includes("min-width") ? desktop : false,
    media: query,
    addEventListener: () => {},
    removeEventListener: () => {},
  }));
  vi.stubGlobal(
    "fetch",
    vi.fn(async (input: string) => {
      const respond = responses[input.split("?")[0]];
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
  localStorage.clear();
  vi.unstubAllGlobals();
});

describe("settings layout", () => {
  it("settingsShowsItsListInThePanelSlot", async () => {
    renderAt("/settings/accounts");

    const slot = await screen.findByRole("complementary", {
      name: "Settings",
    });
    expect(
      within(slot).getByRole("heading", { name: "General" }),
    ).toBeInTheDocument();
    expect(
      within(slot).getByRole("link", { name: "Accounts" }),
    ).toHaveAttribute("aria-current", "page");
    expect(
      within(slot).getByRole("link", { name: "Institutions" }),
    ).toHaveAttribute("href", "/settings/institutions");
    // The accounts panel isn't rendered, and Settings' list can't be hidden.
    expect(
      screen.queryByRole("complementary", { name: "Accounts" }),
    ).not.toBeInTheDocument();
    expect(
      screen.queryByRole("button", { name: "Add asset" }),
    ).not.toBeInTheDocument();
    expect(
      screen.queryByRole("button", { name: "Hide accounts" }),
    ).not.toBeInTheDocument();
    expect(
      screen.queryByRole("button", { name: "Show accounts" }),
    ).not.toBeInTheDocument();
  });

  it("leavingSettingsBringsTheAccountsPanelBack", async () => {
    const user = userEvent.setup();
    renderAt("/settings/institutions");
    const slot = await screen.findByRole("complementary", {
      name: "Settings",
    });
    expect(
      within(slot).getByRole("link", { name: "Institutions" }),
    ).toHaveAttribute("aria-current", "page");

    await user.click(screen.getByRole("link", { name: "Home" }));

    expect(
      await screen.findByRole("complementary", { name: "Accounts" }),
    ).toBeInTheDocument();
    expect(
      screen.queryByRole("complementary", { name: "Settings" }),
    ).not.toBeInTheDocument();
    expect(
      screen.getByRole("button", { name: "Hide accounts" }),
    ).toBeInTheDocument();
  });

  it("phoneSettingsIndexIsTheSectionList", async () => {
    const router = renderAt("/settings", false);

    const page = await screen.findByRole("main");
    expect(
      await within(page).findByRole("heading", { level: 1, name: "Settings" }),
    ).toBeInTheDocument();
    expect(
      within(page).getByRole("link", { name: "Accounts" }),
    ).toHaveAttribute("href", "/settings/accounts");
    expect(
      within(page).getByRole("link", { name: "Institutions" }),
    ).toHaveAttribute("href", "/settings/institutions");
    expect(router.state.location.pathname).toBe("/settings");
  });

  it("phoneSectionHasABackLinkToTheList", async () => {
    const user = userEvent.setup();
    const router = renderAt("/settings/institutions", false);

    await user.click(
      await screen.findByRole("link", { name: "Back to Settings" }),
    );

    expect(router.state.location.pathname).toBe("/settings");
  });

  it("phonePanelButtonOpensTheSectionList", async () => {
    const user = userEvent.setup();
    renderAt("/settings/accounts", false);

    await user.click(await screen.findByRole("button", { name: "Settings" }));

    const sheet = screen.getByRole("dialog", { name: "Settings" });
    expect(
      within(sheet).getByRole("link", { name: "Institutions" }),
    ).toBeInTheDocument();
    expect(
      within(sheet).queryByRole("button", { name: "Add asset" }),
    ).not.toBeInTheDocument();
  });
});
