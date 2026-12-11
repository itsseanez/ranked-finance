import { useEffect } from "react";

// How many overlays hold the lock now, and the page's own overflow from before the first one.
// Module-level, so a sheet opened over the phone menu doesn't unlock the page when it closes.
let holders = 0;
let previous = "";

/** While active, the page behind an overlay (dialog, menu, sheet) can't scroll. Locks nest. */
export function useScrollLock(active: boolean) {
  useEffect(() => {
    if (!active) return;
    const root = document.documentElement;
    if (holders === 0) {
      previous = root.style.overflow;
      root.style.overflow = "hidden";
    }
    holders += 1;
    return () => {
      holders -= 1;
      if (holders === 0) root.style.overflow = previous;
    };
  }, [active]);
}
