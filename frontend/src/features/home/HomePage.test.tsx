import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { cleanup, render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { createMemoryRouter, RouterProvider } from "react-router";
import { afterEach, describe, expect, it, vi } from "vitest";
import { HomePage } from "@/features/home/HomePage";

// jsdom has no layout, so the chart's ResponsiveContainer needs a stand-in ResizeObserver.
class NoResize {
  observe() {}
  unobserve() {}
  disconnect() {}
}

function renderAt(path: string, role?: "admin" | "member" | "guest") {
  const fetch = vi.fn(async (url: string) =>
    url === "/api/v1/me" && role
      ? Response.json({ id: "u1", role })
      : url === "/api/v1/net-worth?scope=me"
        ? Response.json({
            total: "999.50",
            changeThisWeek: null,
            currency: "USD",
            groups: [],
          })
        : url === "/api/v1/net-worth"
          ? Response.json({
              total: "1234.56",
              changeThisWeek: "12.00",
              currency: "USD",
              groups: [],
            })
          : url.startsWith("/api/v1/net-worth/history")
            ? Response.json({
                points: [
                  { date: "2026-12-21", value: "1200.00" },
                  { date: "2026-12-22", value: "1210.00" },
                ],
              })
            : Response.json({}, { status: 500 }),
  );
  vi.stubGlobal("fetch", fetch);
  vi.stubGlobal("ResizeObserver", NoResize);
  const router = createMemoryRouter([{ path: "/", element: <HomePage /> }], {
    initialEntries: [path],
  });
  render(
    <QueryClientProvider client={new QueryClient()}>
      <RouterProvider router={router} />
    </QueryClientProvider>,
  );
  return { router, fetch };
}

afterEach(() => {
  vi.unstubAllGlobals();
  window.localStorage.removeItem("home-scope");
});

const urls = (fetch: ReturnType<typeof vi.fn>) =>
  fetch.mock.calls.map(([url]) => String(url));

describe("HomePage", () => {
  it("homeShowsTheTypeFilterAndKeepsTheRange", async () => {
    const { router, fetch } = renderAt("/");
    await screen.findByText("$1,234.56");

    await userEvent.click(screen.getByRole("button", { name: "1Y" }));
    await userEvent.click(screen.getByRole("radio", { name: "Loans" }));

    expect(router.state.location.pathname + router.state.location.search).toBe(
      "/?type=loans",
    );
    await vi.waitFor(() =>
      expect(fetch.mock.calls.map(([url]) => String(url))).toContain(
        "/api/v1/net-worth/history?range=1y&group=loans",
      ),
    );
  });

  it("homeScopeRoundTripsThroughTheUrlAndThisBrowser", async () => {
    const first = renderAt("/", "member");
    await screen.findByText("$1,234.56");

    await userEvent.click(
      await screen.findByRole("radio", { name: "Just me" }),
    );

    expect(first.router.state.location.search).toBe("?scope=me");
    await screen.findByText("$999.50");
    await vi.waitFor(() =>
      expect(urls(first.fetch)).toContain(
        "/api/v1/net-worth/history?range=30d&scope=me",
      ),
    );
    expect(window.localStorage.getItem("home-scope")).toBe("me");
    cleanup();

    // Next visit, no scope in the link: this browser remembers Just me.
    const second = renderAt("/", "member");
    expect(await screen.findByRole("radio", { name: "Just me" })).toBeChecked();
    await screen.findByText("$999.50");

    await userEvent.click(screen.getByRole("radio", { name: "Household" }));
    expect(second.router.state.location.search).toBe("");
    await screen.findByText("$1,234.56");
    expect(window.localStorage.getItem("home-scope")).toBe("household");
  });

  it("guestsSeeNoScopeSwitchAndOnlyTheHousehold", async () => {
    window.localStorage.setItem("home-scope", "me");
    const { fetch } = renderAt("/?scope=me", "guest");
    await screen.findByText("$1,234.56");
    await vi.waitFor(() => expect(urls(fetch)).toContain("/api/v1/me"));

    expect(screen.queryByRole("radio", { name: "Just me" })).toBeNull();
    expect(urls(fetch).some((url) => url.includes("scope=me"))).toBe(false);
  });
});
