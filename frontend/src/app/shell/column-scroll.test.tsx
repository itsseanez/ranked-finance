import { fireEvent, render, screen } from "@testing-library/react";
import { act } from "react";
import { createMemoryRouter, Outlet, RouterProvider } from "react-router";
import { afterEach, describe, expect, it, vi } from "vitest";
import { AppShell } from "@/app/shell/AppShell";
import { useScrollLock } from "@/lib/use-scroll-lock";
import { usePageScroller } from "@/lib/page-scroll";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";

function Page({ name }: { name: string }) {
  const scroller = usePageScroller();
  return (
    <p>
      {name} {scroller ? "in column" : "in window"}
    </p>
  );
}

function Locked() {
  useScrollLock(true);
  return <p>Locked</p>;
}

// Positions are kept per history entry for the life of the tab, so each test starts its own.
let entries = 0;

function renderShell(desktop = true, entry = "/a") {
  const listeners = new Set<() => void>();
  let isDesktop = desktop;
  vi.stubGlobal("matchMedia", (query: string) => ({
    get matches() {
      return query.includes("min-width") ? isDesktop : false;
    },
    media: query,
    addEventListener: (_: string, listener: () => void) =>
      listeners.add(listener),
    removeEventListener: (_: string, listener: () => void) =>
      listeners.delete(listener),
  }));
  vi.stubGlobal(
    "fetch",
    vi.fn(async () => Response.json([])),
  );
  vi.spyOn(window, "scrollTo").mockImplementation(() => {});
  const router = createMemoryRouter(
    [
      {
        element: <AppShell />,
        children: [
          { path: "/a", element: <Page name="A" /> },
          { path: "/b", element: <Page name="B" /> },
          { path: "/locked", element: <Locked /> },
          { path: "*", element: <Outlet /> },
        ],
      },
    ],
    { initialEntries: [{ pathname: entry, key: `test-${entries++}` }] },
  );
  render(
    <QueryClientProvider client={new QueryClient()}>
      <RouterProvider router={router} />
    </QueryClientProvider>,
  );
  const resize = (next: boolean) =>
    act(() => {
      isDesktop = next;
      listeners.forEach((listener) => listener());
    });
  return { router, resize };
}

/** The page's own scroller: `main`'s parent. */
const column = () => screen.getByRole("main").parentElement!;

function scrollTo(top: number) {
  column().scrollTop = top;
  fireEvent.scroll(column());
}

afterEach(() => {
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
});

describe("the desktop content column", () => {
  it("startsANewPageAtTheTopAndReturnsOnBack", async () => {
    const { router } = renderShell();
    scrollTo(700);

    await act(() => router.navigate("/b"));
    expect(screen.getByText("B in column")).toBeInTheDocument();
    expect(column().scrollTop).toBe(0);

    scrollTo(150);
    await act(() => router.navigate(-1));
    expect(column().scrollTop).toBe(700);

    await act(() => router.navigate(1));
    expect(column().scrollTop).toBe(150);
  });

  it("staysPutWhenANavigationPreventsTheReset", async () => {
    const { router } = renderShell();
    scrollTo(700);

    // How Reports writes its period, filters, and views to the URL.
    await act(() =>
      router.navigate("/a?period=year", {
        replace: true,
        preventScrollReset: true,
      }),
    );
    expect(column().scrollTop).toBe(700);

    await act(() => router.navigate("/a?period=month"));
    expect(column().scrollTop).toBe(0);
  });

  it("keepsThePositionWhenTheLayoutChanges", () => {
    const { resize } = renderShell();
    scrollTo(700);

    resize(false);
    expect(screen.getByText("A in window")).toBeInTheDocument();
    expect(window.scrollTo).toHaveBeenLastCalledWith(0, 700);

    resize(true);
    expect(column().scrollTop).toBe(700);
  });

  it("scrollKeysMoveThePageWhenNothingInItHasFocus", () => {
    renderShell();
    vi.spyOn(column(), "clientHeight", "get").mockReturnValue(800);
    vi.spyOn(column(), "scrollHeight", "get").mockReturnValue(5000);

    fireEvent.keyDown(document.body, { key: "PageDown" });
    expect(column().scrollTop).toBe(700);
    fireEvent.keyDown(document.body, { key: " ", shiftKey: true });
    expect(column().scrollTop).toBe(0);
    // A rail link keeps focus after it's clicked.
    fireEvent.keyDown(screen.getByRole("link", { name: "Reports" }), {
      key: "PageDown",
    });
    expect(column().scrollTop).toBe(700);
    // A button uses Space itself.
    fireEvent.keyDown(screen.getByRole("button", { name: "Hide accounts" }), {
      key: " ",
    });
    expect(column().scrollTop).toBe(700);
  });

  it("scrollKeysDoNothingBehindADialog", () => {
    renderShell(true, "/locked");
    vi.spyOn(column(), "clientHeight", "get").mockReturnValue(800);
    vi.spyOn(column(), "scrollHeight", "get").mockReturnValue(5000);

    fireEvent.keyDown(document.body, { key: "PageDown" });
    expect(column().scrollTop).toBe(0);
  });
});

describe("the phone layout", () => {
  it("scrollsTheWindow", () => {
    renderShell(false);
    expect(screen.getByText("A in window")).toBeInTheDocument();
    expect(document.querySelector("[data-shell-columns]")).toBeNull();
  });
});
