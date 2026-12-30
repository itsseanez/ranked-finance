import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { render, screen } from "@testing-library/react";
import { MemoryRouter } from "react-router";
import { afterEach, describe, expect, it, vi } from "vitest";
import { Sidebar } from "@/app/shell/Sidebar";

afterEach(() => vi.unstubAllGlobals());

describe("Sidebar", () => {
  it("theUnreadCountIsInTheNotificationsLinksName", () => {
    vi.stubGlobal(
      "fetch",
      vi.fn(async () => Response.json({})),
    );
    render(
      <QueryClientProvider client={new QueryClient()}>
        <MemoryRouter>
          <Sidebar unreadCount={3} />
        </MemoryRouter>
      </QueryClientProvider>,
    );
    expect(
      screen.getByRole("link", { name: "Notifications, 3 unread" }),
    ).toHaveAttribute("href", "/notifications");
  });
});
