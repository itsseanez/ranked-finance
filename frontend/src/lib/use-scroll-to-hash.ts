import { useEffect } from "react";
import { useLocation } from "react-router";

/**
 * Jumps to the card named by the URL's `#id` once the page has what it needs to draw it (`ready`):
 * scrolls it to the top of the view and moves focus to it, so a keyboard or screen-reader user
 * lands where the link said. The target needs `tabIndex={-1}` to take focus.
 */
export function useScrollToHash(ready = true) {
  const { hash } = useLocation();
  useEffect(() => {
    if (!ready || hash.length < 2) return;
    const target = document.getElementById(decodeURIComponent(hash.slice(1)));
    if (!target) return;
    target.scrollIntoView?.({ block: "start" });
    target.focus({ preventScroll: true });
  }, [hash, ready]);
}
