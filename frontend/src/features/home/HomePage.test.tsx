import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { act, render, screen, within } from "@testing-library/react";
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

const layout = (device: "web" | "phone", ...keys: string[]) => ({
  page: "home",
  device,
  cards: keys.map((key) =>
    key.startsWith("-")
      ? { key: key.slice(1), hidden: true }
      : { key, hidden: false },
  ),
});

function renderAt(
  path: string,
  role?: "admin" | "member" | "guest",
  { layouts }: { layouts?: ReturnType<typeof layout>[] } = {},
) {
  const fetch = vi.fn(async (url: string, init?: RequestInit) =>
    url.startsWith("/api/v1/card-layouts") && layouts
      ? init?.method === "GET"
        ? Response.json({ layouts })
        : new Response(null, { status: 204 })
      : url === "/api/v1/ranks" && layouts
        ? Response.json({ rank: "gold", ladder: [], progress: [] })
        : url === "/api/v1/peers" && layouts
          ? Response.json({ usOnly: true })
          : url === "/api/v1/me" && role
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

  it("homeHasNoJustMeSwitchAndShowsTheHousehold", async () => {
    // Even an old link or a remembered choice from before can't bring it back.
    window.localStorage.setItem("home-scope", "me");
    const { fetch } = renderAt("/?scope=me", "member");
    await screen.findByText("$1,234.56");
    await vi.waitFor(() =>
      expect(
        urls(fetch).some((url) => url.startsWith("/api/v1/net-worth/history")),
      ).toBe(true),
    );

    expect(screen.queryByRole("radio", { name: "Just me" })).toBeNull();
    expect(urls(fetch).some((url) => url.includes("scope=me"))).toBe(false);
  });
});

describe("HomePage customized", () => {
  /** A stand-in for the window's width: `resize` crosses the 900px line. */
  const screenIs = (wide: boolean) => {
    const listeners = new Set<() => void>();
    let isWide = wide;
    vi.stubGlobal("matchMedia", (query: string) => ({
      get matches() {
        return isWide && query.includes("900px");
      },
      addEventListener: (_: string, listener: () => void) =>
        listeners.add(listener),
      removeEventListener: (_: string, listener: () => void) =>
        listeners.delete(listener),
    }));
    return (next: boolean) =>
      act(() => {
        isWide = next;
        listeners.forEach((listener) => listener());
      });
  };
  /** The cards in page order, by a piece of each one. */
  const shown = () => {
    const page = document.body.textContent ?? "";
    return (
      [
        ["net_worth", "$1,234.56"],
        ["road_to_legend", "ROAD TO LEGEND"],
        ["compare", "How you compare"],
      ] as const
    )
      .filter(([, words]) => page.includes(words))
      .sort(([, a], [, b]) => page.indexOf(a) - page.indexOf(b))
      .map(([key]) => key);
  };
  const customize = () => screen.getByRole("button", { name: "Customize" });
  const writes = (fetch: ReturnType<typeof renderAt>["fetch"]) =>
    fetch.mock.calls
      .filter(([, init]) => init?.method !== "GET")
      .map(([url, init]) => ({
        method: init?.method,
        url,
        body: init?.body ? JSON.parse(String(init.body)) : undefined,
      }));

  it("cardsFollowYourOrderAndSkipHiddenOnes", async () => {
    screenIs(true);
    renderAt("/", "member", {
      layouts: [layout("web", "compare", "-road_to_legend", "net_worth")],
    });
    await screen.findByText("$1,234.56");

    await vi.waitFor(() => expect(shown()).toEqual(["compare", "net_worth"]));
  });

  it("changesShowAtOnceAndAreSavedOnceForThisDevice", async () => {
    screenIs(true);
    const { fetch } = renderAt("/", "member", { layouts: [] });
    await vi.waitFor(() =>
      expect(shown()).toEqual(["net_worth", "road_to_legend", "compare"]),
    );

    await userEvent.click(customize());
    await userEvent.click(
      screen.getByRole("button", { name: "Move Net worth down" }),
    );
    await userEvent.click(
      screen.getByRole("switch", { name: "Show How you compare" }),
    );
    // The open panel names every card, so look at the page alone.
    await userEvent.click(screen.getByRole("button", { name: "Done" }));
    expect(shown()).toEqual(["road_to_legend", "net_worth"]);

    await vi.waitFor(() => expect(writes(fetch)).toHaveLength(1));
    expect(writes(fetch)[0]).toEqual({
      method: "PUT",
      url: "/api/v1/card-layouts/home/web",
      body: {
        cards: layout("web", "road_to_legend", "net_worth", "-compare").cards,
      },
    });
  });

  it("resetDeletesTheLayoutAndShowsTheDefault", async () => {
    screenIs(true);
    const { fetch } = renderAt("/", "member", {
      layouts: [layout("web", "compare", "net_worth", "-road_to_legend")],
    });
    await vi.waitFor(() => expect(shown()).toEqual(["compare", "net_worth"]));

    await userEvent.click(customize());
    await userEvent.click(screen.getByRole("button", { name: "Reset layout" }));
    await userEvent.click(screen.getByRole("button", { name: "Done" }));

    expect(shown()).toEqual(["net_worth", "road_to_legend", "compare"]);
    await vi.waitFor(() =>
      expect(writes(fetch)).toEqual([
        {
          method: "DELETE",
          url: "/api/v1/card-layouts/home/web",
          body: undefined,
        },
      ]),
    );
  });

  it("crossingThePhoneWidthSwitchesLayouts", async () => {
    const resize = screenIs(true);
    const { fetch } = renderAt("/", "member", {
      layouts: [
        layout("web", "compare", "net_worth", "-road_to_legend"),
        layout("phone", "net_worth", "-compare", "-road_to_legend"),
      ],
    });
    await vi.waitFor(() => expect(shown()).toEqual(["compare", "net_worth"]));

    resize(false);
    expect(shown()).toEqual(["net_worth"]);
    resize(true);
    await vi.waitFor(() => expect(shown()).toEqual(["compare", "net_worth"]));
    expect(writes(fetch)).toEqual([]);
  });

  it("aChangeWaitingToSaveGoesToTheDeviceItWasMadeOn", async () => {
    const resize = screenIs(true);
    const { fetch } = renderAt("/", "member", { layouts: [] });
    await vi.waitFor(() => expect(shown()).toHaveLength(3));
    await userEvent.click(customize());
    await userEvent.click(
      screen.getByRole("switch", { name: "Show Net worth" }),
    );

    resize(false);

    await vi.waitFor(() => expect(writes(fetch)).toHaveLength(1));
    expect(writes(fetch)[0].url).toBe("/api/v1/card-layouts/home/web");
  });

  it("aFailedSaveKeepsTheChangeAndRetries", async () => {
    screenIs(true);
    const { fetch } = renderAt("/", "member", { layouts: [] });
    await vi.waitFor(() => expect(shown()).toHaveLength(3));
    const answer = fetch.getMockImplementation()!;
    fetch.mockImplementation(async (url, init) =>
      init?.method === "PUT"
        ? Response.json({}, { status: 500 })
        : answer(url, init),
    );
    await userEvent.click(customize());
    const road = screen.getByRole("switch", { name: "Show Road to Legend" });
    await userEvent.click(road);
    await screen.findByText("Your layout couldn't be saved.");
    expect(road).toHaveAttribute("aria-checked", "false");

    fetch.mockImplementation(answer);
    await userEvent.click(screen.getByRole("button", { name: "Retry" }));

    await vi.waitFor(() =>
      expect(
        screen.queryByText("Your layout couldn't be saved."),
      ).not.toBeInTheDocument(),
    );
    expect(writes(fetch)).toHaveLength(2);
    expect(road).toHaveAttribute("aria-checked", "false");
  });

  it("aFailedSaveShowsRetryAfterClosingThePanel", async () => {
    screenIs(true);
    const { fetch } = renderAt("/", "member", { layouts: [] });
    await vi.waitFor(() => expect(shown()).toHaveLength(3));
    const answer = fetch.getMockImplementation()!;
    fetch.mockImplementation(async (url, init) =>
      init?.method === "PUT"
        ? Response.json({}, { status: 500 })
        : answer(url, init),
    );
    await userEvent.click(customize());
    await userEvent.click(
      screen.getByRole("switch", { name: "Show Road to Legend" }),
    );
    await userEvent.click(screen.getByRole("button", { name: "Done" }));

    await screen.findByText("Your layout couldn't be saved.");
    expect(shown()).toEqual(["net_worth", "compare"]);

    fetch.mockImplementation(answer);
    await userEvent.click(screen.getByRole("button", { name: "Retry" }));

    await vi.waitFor(() =>
      expect(
        screen.queryByText("Your layout couldn't be saved."),
      ).not.toBeInTheDocument(),
    );
    expect(writes(fetch)).toHaveLength(2);
    expect(writes(fetch)[1].url).toBe("/api/v1/card-layouts/home/web");
  });

  it("withEveryCardHiddenThePageSaysSoAndOffersCustomize", async () => {
    screenIs(true);
    renderAt("/", "member", {
      layouts: [layout("web", "-net_worth", "-road_to_legend", "-compare")],
    });

    const message = await screen.findByText(
      "All cards on this page are hidden",
    );
    expect(shown()).toEqual([]);
    await userEvent.click(
      await within(message.parentElement!).findByRole("button", {
        name: "Customize",
      }),
    );
    expect(
      screen.getByRole("dialog", { name: "Customize Home" }),
    ).toBeInTheDocument();
  });

  it("aGuestHasNoCustomize", async () => {
    screenIs(true);
    renderAt("/", "guest", { layouts: [] });
    await vi.waitFor(() => expect(shown()).toHaveLength(3));

    expect(
      screen.queryByRole("button", { name: "Customize" }),
    ).not.toBeInTheDocument();
  });
});
