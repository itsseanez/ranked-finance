import { useVirtualizer, useWindowVirtualizer } from "@tanstack/react-virtual";
import { createContext, useContext } from "react";

/**
 * What the page scrolls in: on desktop the shell's content column, which scrolls on its own beside
 * the rail and the accounts panel; null when the window scrolls (phones, and pages outside the
 * shell).
 */
export const PageScrollContext = createContext<HTMLElement | null>(null);

export const usePageScroller = () => useContext(PageScrollContext);

/** An element's distance from the top of the scrolled page, however far it is scrolled now. */
export function pageOffsetOf(element: Element, scroller: HTMLElement | null) {
  const { top } = element.getBoundingClientRect();
  return scroller
    ? top - scroller.getBoundingClientRect().top + scroller.scrollTop
    : top + window.scrollY;
}

/**
 * A virtualizer for a list that scrolls with the page, whichever of the two scrolls. Both hooks
 * always run (hooks can't be conditional); the one not in use is disabled and measures nothing.
 */
export function usePageVirtualizer(options: {
  count: number;
  estimateSize: (index: number) => number;
  overscan: number;
  /** The list's `pageOffsetOf`. */
  scrollMargin: number;
}) {
  const scroller = usePageScroller();
  // This build has no React Compiler, so there's no memoization for a virtualizer to defeat.
  // oxlint-disable-next-line react/incompatible-library
  const inWindow = useWindowVirtualizer({
    ...options,
    enabled: scroller === null,
  });
  // oxlint-disable-next-line react/incompatible-library
  const inColumn = useVirtualizer({
    ...options,
    enabled: scroller !== null,
    getScrollElement: () => scroller,
    initialOffset: () => scroller?.scrollTop ?? 0,
  });
  return scroller ? inColumn : inWindow;
}
