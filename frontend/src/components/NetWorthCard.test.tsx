import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { createMemoryRouter, RouterProvider } from "react-router";
import { afterEach, describe, expect, it, vi } from "vitest";
import { NetWorthCard } from "@/components/NetWorthCard";

// jsdom has no layout, so the chart's ResponsiveContainer needs a stand-in ResizeObserver.
class NoResize {
  observe() {}
  unobserve() {}
  disconnect() {}
}

const netWorth = {
  total: "1234.56",
  changeThisWeek: "12.00",
  currency: "USD",
  groups: [],
};

function renderAt(path: string) {
  const fetch = vi.fn(async (url: string) =>
    Response.json(
      url === "/api/v1/net-worth"
        ? netWorth
        : url.startsWith("/api/v1/net-worth/history")
          ? {
              points: [
                { date: "2026-12-21", value: "1200.00" },
                { date: "2026-12-22", value: "1210.00" },
              ],
            }
          : [],
    ),
  );
  vi.stubGlobal("fetch", fetch);
  vi.stubGlobal("ResizeObserver", NoResize);
  const router = createMemoryRouter(
    [{ path: "/", element: <NetWorthCard /> }],
    {
      initialEntries: [path],
    },
  );
  render(
    <QueryClientProvider client={new QueryClient()}>
      <RouterProvider router={router} />
    </QueryClientProvider>,
  );
  return { router, fetch };
}

const urls = (fetch: ReturnType<typeof vi.fn>) =>
  fetch.mock.calls.map(([url]) => String(url));

afterEach(() => {
  vi.unstubAllGlobals();
});

// Moved from the old Accounts page's tests when the card moved to Home (Dec 22, 2026).
describe("NetWorthCard type filter", () => {
  it("filterNarrowsTheChart", async () => {
    const { router, fetch } = renderAt("/");
    await screen.findByText("$1,234.56");

    await userEvent.click(screen.getByRole("radio", { name: "Loans" }));

    expect(router.state.location.search).toBe("?type=loans");
    await vi.waitFor(() =>
      expect(urls(fetch)).toContain(
        "/api/v1/net-worth/history?range=30d&group=loans",
      ),
    );
  });

  it("filterFromTheUrlKeepsTheChartRange", async () => {
    const { router, fetch } = renderAt("/?type=cash");
    await screen.findByText("$1,234.56");

    await userEvent.click(screen.getByRole("button", { name: "1Y" }));
    await userEvent.click(screen.getByRole("radio", { name: "All" }));

    expect(router.state.location.search).toBe("");
    await vi.waitFor(() =>
      expect(urls(fetch)).toContain("/api/v1/net-worth/history?range=1y"),
    );
    expect(urls(fetch)).toContain(
      "/api/v1/net-worth/history?range=1y&group=cash",
    );
  });
});
