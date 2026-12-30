import { render, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { act } from "react";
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
    Response.json({
      total: "100.00",
      currency: "USD",
      groups: [
        {
          key: "cash",
          total: "100.00",
          accountCount: 1,
          accounts: [
            {
              id: "a1",
              name: "Checking",
              kind: "cash",
              balance: "100.00",
              currency: "USD",
            },
          ],
        },
      ],
    }),
};

/** Renders the whole app at `path`, at desktop width unless `desktop` is false. */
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
      // Pages behind the shell may ask for more; an empty list keeps them quiet.
      return respond ? respond() : Response.json([]);
    }),
  );
  const router = createMemoryRouter(routes, { initialEntries: [path] });
  const queryClient = createSessionQueryClient(
    (to) => void router.navigate(to, { replace: true }),
    () => router.state.location.pathname + router.state.location.search,
  );
  const view = render(
    <AppProviders router={router} queryClient={queryClient} />,
  );
  return { router, view };
}

afterEach(() => {
  localStorage.clear();
  vi.unstubAllGlobals();
});

describe("app shell", () => {
  it("railHasNoCollapseButtonAndShowsLabels", async () => {
    renderAt("/");

    const rail = await screen.findByRole("navigation", { name: "Main" });
    expect(
      screen.queryByRole("button", { name: /collapse|expand/i }),
    ).not.toBeInTheDocument();
    expect(within(rail).getByRole("link", { name: "Home" })).toHaveTextContent(
      "Home",
    );
    expect(within(rail).getByRole("link", { name: "Ranks" })).toHaveTextContent(
      "Ranks",
    );
  });

  it("railHasNoAccountsItem", async () => {
    renderAt("/");

    const rail = await screen.findByRole("navigation", { name: "Main" });
    expect(
      within(rail)
        .getAllByRole("link")
        .map((link) => link.textContent),
    ).toEqual(["Home", "Plan", "Reports", "Money", "Ranks"]);
  });

  it("panelIsOpenByDefault", async () => {
    renderAt("/");

    const panel = await screen.findByRole("complementary", {
      name: "Accounts",
    });
    expect(
      await within(panel).findByRole("link", { name: /Checking/ }),
    ).toBeInTheDocument();
    const tab = screen.getByRole("button", { name: "Hide accounts" });
    expect(tab).toHaveAttribute("aria-expanded", "true");
    expect(tab).toHaveAttribute("aria-controls", panel.id);
  });

  it("edgeTabHidesAndShowsThePanel", async () => {
    const user = userEvent.setup();
    const first = renderAt("/");
    const panel = await screen.findByRole("complementary", {
      name: "Accounts",
    });
    await within(panel).findByRole("link", { name: /Checking/ });
    const tab = screen.getByRole("button", { name: "Hide accounts" });
    // The tab sits outside the column, so it isn't clipped or made inert with it.
    expect(panel).not.toContainElement(tab);
    expect(screen.queryByRole("button", { name: "Show accounts" })).toBeNull();

    await user.click(tab);

    expect(panel).toHaveClass("w-0");
    expect(panel).toHaveAttribute("inert");
    // The same button now shows the panel, and focus stays on it.
    expect(tab).toHaveAccessibleName("Show accounts");
    expect(tab).toHaveAttribute("aria-expanded", "false");
    expect(tab).toHaveAttribute("aria-controls", panel.id);
    expect(tab).toHaveFocus();
    expect(screen.queryByRole("button", { name: "Hide accounts" })).toBeNull();

    await user.click(tab);
    expect(panel).toHaveClass("w-[300px]");
    expect(panel).not.toHaveAttribute("inert");
    expect(tab).toHaveAccessibleName("Hide accounts");
    expect(tab).toHaveAttribute("aria-expanded", "true");
    expect(tab).toHaveFocus();
    expect(screen.queryByRole("button", { name: "Show accounts" })).toBeNull();

    // Hidden again, a remount (a reload) still has it hidden…
    await user.click(tab);
    first.view.unmount();
    const { router } = renderAt("/");
    await screen.findByRole("heading", { name: "Home" });
    expect(
      screen.getByRole("button", { name: "Show accounts" }),
    ).toHaveAttribute("aria-expanded", "false");
    expect(document.getElementById("side-panel")).toHaveClass("w-0");

    // …and so does another page.
    await act(() => router.navigate("/ranks"));
    expect(
      screen.getByRole("button", { name: "Show accounts" }),
    ).toBeInTheDocument();
    expect(document.getElementById("side-panel")).toHaveAttribute("inert");
  });

  it("hiddenPanelTakesNoFocus", async () => {
    localStorage.setItem("accounts-panel-open", "false");
    renderAt("/");
    await screen.findByRole("button", { name: "Show accounts" });
    const panel = document.getElementById("side-panel")!;
    await within(panel).findByRole("link", { name: /Checking/ });
    // jsdom and user-event don't honor `inert` (Tab walks into the column), so this checks what the
    // browser relies on: the hidden column is inert and has no width. The real Tab check is the
    // browser check's.
    expect(panel).toHaveAttribute("inert");
    expect(panel).toHaveClass("w-0", "overflow-hidden");
  });

  it("thereIsNoEdgeTabAtPhoneWidth", async () => {
    const user = userEvent.setup();
    renderAt("/", false);
    await user.click(await screen.findByRole("button", { name: "Accounts" }));
    const sheet = screen.getByRole("dialog", { name: "Accounts" });
    await within(sheet).findByRole("link", { name: /Checking/ });
    expect(
      screen.queryByRole("button", { name: /(Hide|Show) accounts/ }),
    ).toBeNull();
  });

  it("phoneSheetOpensClosesOnEscapeAndReturnsFocus", async () => {
    const user = userEvent.setup();
    renderAt("/", false);
    const button = await screen.findByRole("button", { name: "Accounts" });
    expect(button).toHaveAttribute("aria-expanded", "false");

    await user.click(button);

    const sheet = screen.getByRole("dialog", { name: "Accounts" });
    expect(
      await within(sheet).findByRole("link", { name: /Checking/ }),
    ).toBeInTheDocument();
    expect(sheet).toContainElement(document.activeElement as HTMLElement);

    await user.keyboard("{Escape}");

    expect(
      screen.queryByRole("dialog", { name: "Accounts" }),
    ).not.toBeInTheDocument();
    expect(button).toHaveFocus();
    expect(button).toHaveAttribute("aria-expanded", "false");
  });

  it("phoneSheetClosesWithTheX", async () => {
    const user = userEvent.setup();
    renderAt("/", false);
    await user.click(await screen.findByRole("button", { name: "Accounts" }));
    const sheet = screen.getByRole("dialog", { name: "Accounts" });
    await within(sheet).findByRole("link", { name: /Checking/ });

    await user.click(within(sheet).getByRole("button", { name: "Close" }));

    expect(
      screen.queryByRole("dialog", { name: "Accounts" }),
    ).not.toBeInTheDocument();
  });

  it("addButtonsCloseThePhoneSheetFirst", async () => {
    const user = userEvent.setup();
    renderAt("/", false);
    for (const name of ["New account", "New cash account"]) {
      await user.click(await screen.findByRole("button", { name: "Accounts" }));
      const sheet = screen.getByRole("dialog", { name: "Accounts" });
      await within(sheet).findByRole("link", { name: /Checking/ });

      await user.click(within(sheet).getByRole("button", { name }));

      expect(
        screen.queryByRole("dialog", { name: "Accounts" }),
      ).not.toBeInTheDocument();
      expect(screen.getAllByRole("dialog")).toHaveLength(1);
      await user.keyboard("{Escape}");
      expect(screen.queryByRole("dialog")).not.toBeInTheDocument();
      expect(screen.getByRole("button", { name: "Accounts" })).toHaveFocus();
    }
  });

  it("topBarHasOnlyTheSearchBar", async () => {
    renderAt("/");
    await screen.findByRole("heading", { name: "Home" });

    const header = screen.getByRole("banner");
    expect(within(header).getByRole("combobox")).toHaveAccessibleName(
      "Search or run a command",
    );
    expect(within(header).queryAllByRole("button")).toHaveLength(0);
    expect(within(header).queryAllByRole("link")).toHaveLength(0);
    // Nothing mentions Ask any more.
    expect(screen.queryByRole("button", { name: /Ask/ })).toBeNull();
    expect(screen.queryByRole("complementary", { name: "Ask" })).toBeNull();
    // No theme button left at the rail's foot either: the theme lives in the profile menu.
    expect(
      screen.queryByRole("button", { name: /Change theme/ }),
    ).not.toBeInTheDocument();
  });

  it("phoneBarHasASearchButtonAndNoAsk", async () => {
    const user = userEvent.setup();
    renderAt("/", false);
    await screen.findByRole("heading", { name: "Home" });
    const header = screen.getByRole("banner");
    expect(within(header).queryByRole("button", { name: /Ask/ })).toBeNull();
    expect(
      within(header).queryByRole("combobox", {
        name: "Search or run a command",
      }),
    ).toBeNull();
    const search = within(header).getByRole("button", { name: "Search" });

    await user.click(search);

    const input = screen.getByRole("combobox", {
      name: "Search or run a command",
    });
    expect(input).toHaveFocus();
    await user.keyboard("/go");
    expect(screen.getByRole("listbox")).toBeInTheDocument();

    await user.keyboard("{Escape}");
    expect(
      screen.queryByRole("combobox", { name: "Search or run a command" }),
    ).toBeNull();
    expect(search).toHaveFocus();

    // The phone menu has no Ask either.
    await user.click(screen.getByRole("button", { name: "Menu" }));
    const menu = screen.getByRole("navigation", { name: "Main" });
    expect(within(menu).queryByText(/Ask/)).toBeNull();
  });

  it("profileMenuHoldsThemeAndSignOutWithSettingsAndNotificationsOnTheRail", async () => {
    const user = userEvent.setup();
    renderAt("/");
    const button = await screen.findByRole("button", {
      name: "Open account menu",
    });
    expect(button).toHaveAttribute("aria-expanded", "false");

    await user.click(button);

    expect(button).toHaveAttribute("aria-expanded", "true");
    const menu = document.getElementById(
      button.getAttribute("aria-controls")!,
    )!;
    expect(menu).toContainElement(document.activeElement as HTMLElement);
    expect(within(menu).getByText("Owner")).toBeInTheDocument();
    expect(within(menu).getByText("owner@example.com")).toBeInTheDocument();
    expect(within(menu).queryAllByRole("link")).toHaveLength(0);
    const foot = screen.getByRole("navigation", {
      name: "Notifications and settings",
    });
    expect(
      within(foot).getByRole("link", { name: "Notifications" }),
    ).toHaveAttribute("href", "/notifications");
    expect(
      within(foot).getByRole("link", { name: "Settings" }),
    ).toHaveAttribute("href", "/settings");
    expect(within(menu).getByRole("radio", { name: "System" })).toBeChecked();
    await user.click(within(menu).getByRole("radio", { name: "Dark" }));
    expect(document.documentElement.dataset.theme).toBe("dark");
    expect(
      within(menu).getByRole("button", { name: "Sign out" }),
    ).toBeInTheDocument();

    // A click outside closes it.
    await user.click(screen.getByRole("heading", { name: "Home" }));
    expect(button).toHaveAttribute("aria-expanded", "false");
  });

  it("signingOutFromTheProfileMenuGoesToLogin", async () => {
    const user = userEvent.setup();
    const signedIn = responses["/api/v1/me"];
    responses["/logout"] = () => {
      // As on the server: with the session gone, the login page doesn't send you back in.
      responses["/api/v1/me"] = () => new Response(null, { status: 401 });
      return new Response(null, { status: 204 });
    };
    try {
      const { router } = renderAt("/");
      await user.click(
        await screen.findByRole("button", { name: "Open account menu" }),
      );
      await user.click(screen.getByRole("button", { name: "Sign out" }));

      await vi.waitFor(() =>
        expect(router.state.location.pathname).toBe("/login"),
      );
    } finally {
      delete responses["/logout"];
      responses["/api/v1/me"] = signedIn;
    }
  });

  it("escapeClosesTheMenuAndReturnsFocus", async () => {
    const user = userEvent.setup();
    renderAt("/");
    const button = await screen.findByRole("button", {
      name: "Open account menu",
    });
    await user.click(button);
    expect(
      screen.getByRole("button", { name: "Sign out" }),
    ).toBeInTheDocument();

    await user.keyboard("{Escape}");

    expect(button).toHaveAttribute("aria-expanded", "false");
    expect(
      screen.queryByRole("button", { name: "Sign out" }),
    ).not.toBeInTheDocument();
    expect(button).toHaveFocus();
  });

  it("phoneMenuHasTheProfileBlock", async () => {
    const user = userEvent.setup();
    renderAt("/", false);
    await screen.findByRole("heading", { name: "Home" });
    const header = screen.getByRole("banner");
    // The bar's right side holds only Search: no bell or gear.
    expect(within(header).queryAllByRole("link")).toHaveLength(0);

    await user.click(screen.getByRole("button", { name: "Menu" }));

    const menu = screen.getByRole("navigation", { name: "Main" });
    expect(await within(menu).findByText("Owner")).toBeInTheDocument();
    expect(within(menu).getByText("owner@example.com")).toBeInTheDocument();
    expect(
      within(menu).getByRole("link", { name: "Notifications" }),
    ).toHaveAttribute("href", "/notifications");
    expect(
      within(menu).getByRole("link", { name: "Settings" }),
    ).toHaveAttribute("href", "/settings");
    expect(
      within(menu).getByRole("radio", { name: "Dark" }),
    ).toBeInTheDocument();
    expect(
      within(menu).getByRole("button", { name: "Sign out" }),
    ).toBeInTheDocument();
  });

  it("phoneSheetClosesOnALinkToTheCurrentPage", async () => {
    const user = userEvent.setup();
    renderAt("/settings/accounts", false);
    await user.click(await screen.findByRole("button", { name: "Settings" }));
    const sheet = screen.getByRole("dialog", { name: "Settings" });

    await user.click(within(sheet).getByRole("link", { name: "Accounts" }));

    expect(
      screen.queryByRole("dialog", { name: "Settings" }),
    ).not.toBeInTheDocument();
  });
});
