import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { render, screen } from "@testing-library/react";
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

function renderAt(path: string) {
  const fetch = vi.fn(async (url: string) =>
    url === "/api/v1/net-worth"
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
});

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
});
