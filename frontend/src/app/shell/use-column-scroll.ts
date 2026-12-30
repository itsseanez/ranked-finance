import { useContext, useEffect, useLayoutEffect, useRef } from "react";
import {
  UNSAFE_DataRouterStateContext as DataRouterStateContext,
  useLocation,
  useNavigationType,
} from "react-router";

const STORAGE_KEY = "column-scroll-positions";

/** Where each history entry (by its location key) was scrolled to when it was left. */
const positions: Record<string, number> = readPositions();

function readPositions(): Record<string, number> {
  try {
    const stored: unknown = JSON.parse(
      sessionStorage.getItem(STORAGE_KEY) ?? "{}",
    );
    return stored && typeof stored === "object" ? { ...stored } : {};
  } catch {
    return {};
  }
}

/**
 * React Router's ScrollRestoration for the desktop content column, which that component can't do:
 * it only reads and scrolls the window. Same rules: Back and Forward return to where you were (a
 * reload too, when the page is already tall enough on mount; pages whose data loads after mount,
 * like Reports, start at the top, matching the window), a new page starts at the top, and a
 * navigation with `preventScrollReset` stays put. A link's `#id` is left to ScrollRestoration, whose
 * `scrollIntoView` works in any scroller.
 *
 * `column` is null while the window scrolls. Crossing between the two (turning a tablet) keeps the
 * position.
 */
export function useColumnScrollRestoration(column: HTMLElement | null) {
  const location = useLocation();
  const navigationType = useNavigationType();
  // React Router has no public way to read this. column-scroll.test.tsx fails if an upgrade moves it.
  const preventScrollReset =
    useContext(DataRouterStateContext)?.preventScrollReset === true;
  // The last scroll position. By the time a navigation's effects run, the new page is in the DOM
  // and may have cut the scroll short, so reading it then would be too late.
  const top = useRef(0);
  // The history entry the column shows; null while the window scrolls.
  const shown = useRef<string | null>(null);

  useLayoutEffect(() => {
    if (!column) {
      if (shown.current !== null) window.scrollTo(0, top.current);
      shown.current = null;
      return;
    }
    const previous = shown.current;
    if (previous === location.key) return;
    shown.current = location.key;
    if (previous !== null) positions[previous] = top.current;

    const saved =
      navigationType === "POP" ? positions[location.key] : undefined;
    if (previous === null && top.current > 0) {
      scrollColumn(column, top.current);
    } else if (saved !== undefined) {
      scrollColumn(column, saved);
    } else if (!preventScrollReset && !hashTarget(location.hash)) {
      scrollColumn(column, 0);
    }
    top.current = column.scrollTop;
  }, [column, location, navigationType, preventScrollReset]);

  useLayoutEffect(() => {
    const onScroll = () => {
      top.current = column ? column.scrollTop : window.scrollY;
    };
    const target = column ?? window;
    target.addEventListener("scroll", onScroll, { passive: true });
    return () => target.removeEventListener("scroll", onScroll);
  }, [column]);

  useEffect(() => {
    if (!column) return;
    const onPageHide = () => {
      if (shown.current !== null) positions[shown.current] = column.scrollTop;
      try {
        sessionStorage.setItem(STORAGE_KEY, JSON.stringify(positions));
      } catch {
        // Storage can be blocked; a reload then starts at the top.
      }
    };
    window.addEventListener("pagehide", onPageHide);
    return () => window.removeEventListener("pagehide", onPageHide);
  }, [column]);
}

function hashTarget(hash: string): HTMLElement | null {
  if (hash.length < 2) return null;
  try {
    return document.getElementById(decodeURIComponent(hash.slice(1)));
  } catch {
    return null;
  }
}

const scrollColumn = (column: HTMLElement, top: number) => {
  column.scrollTop = top;
};

/** How far each key moves the page, given the column's height. */
const KEY_STEPS: Record<string, (height: number) => number> = {
  ArrowDown: () => 40,
  ArrowUp: () => -40,
  PageDown: (height) => height * 0.875,
  PageUp: (height) => height * -0.875,
  " ": (height) => height * 0.875,
  Home: () => -Infinity,
  End: () => Infinity,
};

/**
 * Keeps the scroll keys working when nothing in the column has focus: right after the page loads,
 * or with a rail link just clicked. Browsers send those keys to the document, which doesn't scroll
 * on desktop. Everywhere else (the column, the accounts panel, menus) the browser already handles
 * them.
 */
export function useColumnScrollKeys(column: HTMLElement | null) {
  useEffect(() => {
    if (!column) return;
    const onKeyDown = (event: KeyboardEvent) => {
      const step = KEY_STEPS[event.key];
      if (!step || event.defaultPrevented) return;
      if (event.metaKey || event.ctrlKey || event.altKey) return;
      if (document.documentElement.dataset.scrollLock !== undefined) return;
      const target = event.target as Element;
      if (target !== document.body && !target.closest?.("[data-rail] a"))
        return;
      event.preventDefault();
      const by = step(column.clientHeight);
      const next =
        column.scrollTop + (event.key === " " && event.shiftKey ? -by : by);
      scrollColumn(column, Math.min(Math.max(next, 0), column.scrollHeight));
    };
    document.addEventListener("keydown", onKeyDown);
    return () => document.removeEventListener("keydown", onKeyDown);
  }, [column]);
}
