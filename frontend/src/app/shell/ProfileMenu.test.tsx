import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { render, screen } from "@testing-library/react";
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
});
