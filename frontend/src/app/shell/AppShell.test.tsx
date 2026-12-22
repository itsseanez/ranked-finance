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
    ).toEqual(["Home", "Plan", "Money", "Ranks"]);
  });

  it("panelIsOpenByDefault", async () => {
    renderAt("/");

    const panel = await screen.findByRole("complementary", {
      name: "Accounts",
    });
    expect(
      await within(panel).findByRole("link", { name: /Checking/ }),
    ).toBeInTheDocument();
    const toggle = screen.getByRole("button", { name: "Hide accounts" });
    expect(toggle).toHaveAttribute("aria-expanded", "true");
    expect(toggle).toHaveAttribute("aria-controls", panel.id);
  });

  it("hideArrowSlidesThePanelAway", async () => {
    const user = userEvent.setup();
    const first = renderAt("/");
    const panel = await screen.findByRole("complementary", {
      name: "Accounts",
    });
    expect(screen.queryByRole("button", { name: "Show accounts" })).toBeNull();

    await user.click(
      within(panel).getByRole("button", { name: "Hide accounts" }),
    );

    expect(panel).toHaveClass("w-0");
    expect(panel).toHaveAttribute("inert");
    const show = screen.getByRole("button", { name: "Show accounts" });
    expect(show).toHaveAttribute("aria-expanded", "false");
    expect(show).toHaveAttribute("aria-controls", panel.id);
    // Focus doesn't fall to the page when the panel it was in goes away.
    expect(show).toHaveFocus();

    await user.click(show);
    expect(panel).toHaveClass("w-[300px]");
    expect(panel).not.toHaveAttribute("inert");
    expect(screen.queryByRole("button", { name: "Show accounts" })).toBeNull();
    expect(
      within(panel).getByRole("button", { name: "Hide accounts" }),
    ).toHaveFocus();

    // Hidden again, a remount (a reload) still has it hidden…
    await user.click(
      within(panel).getByRole("button", { name: "Hide accounts" }),
    );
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

  it("theHideArrowIsntInThePhoneSheet", async () => {
    const user = userEvent.setup();
    renderAt("/", false);
    await user.click(await screen.findByRole("button", { name: "Accounts" }));
    const sheet = screen.getByRole("dialog", { name: "Accounts" });
    await within(sheet).findByRole("link", { name: /Checking/ });
    expect(
      within(sheet).queryByRole("button", { name: "Hide accounts" }),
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
