import { useLayoutEffect, useState } from "react";
import { usePageScroller } from "@/lib/page-scroll";

/**
 * Where a `position: sticky` column should stop, in px from the top. One that fits the view stops
 * `gap` below its top edge. A taller one stops once its last line is `gap` above the bottom edge, so
 * scrolling the page reads all of it and it never needs a scrollbar of its own.
 */
export function useStickyTop(gap = 24) {
  const scroller = usePageScroller();
  // State, not a ref: the column mounts after the page's data loads.
  const [column, ref] = useState<HTMLElement | null>(null);
  const [top, setTop] = useState(gap);
  useLayoutEffect(() => {
    if (!column || typeof ResizeObserver === "undefined") return;
    const measure = () => {
      const view = scroller?.clientHeight ?? window.innerHeight;
      setTop(Math.min(gap, Math.floor(view - column.offsetHeight - gap)));
    };
    measure();
    const observer = new ResizeObserver(measure);
    observer.observe(column);
    if (scroller) observer.observe(scroller);
    window.addEventListener("resize", measure);
    return () => {
      observer.disconnect();
      window.removeEventListener("resize", measure);
    };
  }, [column, scroller, gap]);
  return { ref, top };
}
