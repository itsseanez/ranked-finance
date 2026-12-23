import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { fireEvent, render, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { MemoryRouter } from "react-router";
import { afterEach, describe, expect, it, vi } from "vitest";
import { ProfileMenu } from "@/app/shell/ProfileMenu";

afterEach(() => vi.unstubAllGlobals());

function renderMenu(unreadCount: number) {
  vi.stubGlobal(
    "fetch",
    vi.fn(async () =>
      Response.json({ id: "1", displayName: "Owner", email: "Owner" }),
    ),
  );
  render(
    <QueryClientProvider client={new QueryClient()}>
      <MemoryRouter>
        <ProfileMenu unreadCount={unreadCount} />
      </MemoryRouter>
    </QueryClientProvider>,
  );
}

describe("ProfileMenu", () => {
  it("unreadCountIsInTheButtonsName", async () => {
    const user = userEvent.setup();
    renderMenu(3);

    const button = screen.getByRole("button", {
      name: "Open account menu, 3 unread notifications",
    });
    await user.click(button);

    expect(
      screen.getByRole("link", { name: "Notifications, 3 unread" }),
    ).toBeInTheDocument();
  });

  it("noUnreadMeansThePlainName", () => {
    renderMenu(0);

    expect(
      screen.getByRole("button", { name: "Open account menu" }),
    ).toBeInTheDocument();
  });

  it("emailIsHiddenWhenItMatchesTheName", async () => {
    const user = userEvent.setup();
    renderMenu(0);
    await user.click(screen.getByRole("button", { name: "Open account menu" }));

    expect(await screen.findAllByText("Owner")).toHaveLength(1);
  });

  it("blurWithNoNewFocusKeepsTheMenuOpen", async () => {
    // Safari and Firefox on macOS don't focus a link or button on a mouse click, so clicking inside
    // the menu blurs the focused item with nothing taking focus.
    const user = userEvent.setup();
    renderMenu(0);
    const button = screen.getByRole("button", { name: "Open account menu" });
    await user.click(button);
    const link = screen.getByRole("link", { name: "Notifications" });

    fireEvent.blur(link, { relatedTarget: null });

    expect(button).toHaveAttribute("aria-expanded", "true");
    expect(screen.getByRole("link", { name: "Settings" })).toBeInTheDocument();
  });

  it("focusMovingOutsideClosesTheMenu", async () => {
    const user = userEvent.setup();
    renderMenu(0);
    const outside = document.createElement("button");
    document.body.append(outside);
    const button = screen.getByRole("button", { name: "Open account menu" });
    await user.click(button);

    fireEvent.blur(screen.getByRole("link", { name: "Notifications" }), {
      relatedTarget: outside,
    });

    expect(button).toHaveAttribute("aria-expanded", "false");
    outside.remove();
  });

  it("theMenusThemeIconsKeepTheirNames", async () => {
    const user = userEvent.setup();
    renderMenu(0);
    await user.click(screen.getByRole("button", { name: "Open account menu" }));

    const dialog = screen.getByRole("dialog", { name: "Account menu" });
    for (const label of ["Light", "Dark", "System"]) {
      expect(
        within(dialog).getByRole("radio", { name: label }),
      ).toBeInTheDocument();
      expect(dialog).not.toHaveTextContent(label);
    }
  });
});
