import { ChevronDown } from "lucide-react";
import type { ReactNode } from "react";

/**
 * A picture or badge that opens a menu, with a small arrow on its bottom-right corner, so the
 * picture itself stays centered. The arrow turns over while the menu is open, which it reads from
 * the button around it: that needs `group` and `aria-expanded`.
 */
export function MenuCorner({ children }: { children: ReactNode }) {
  return (
    <span className="relative" aria-hidden>
      {children}
      <span className="absolute -right-1 -bottom-1 grid size-4 place-items-center rounded-full border-2 border-card bg-accent-track text-ink">
        <ChevronDown
          strokeWidth={3}
          className="size-2.5 transition-transform group-aria-expanded:rotate-180 motion-reduce:transition-none"
        />
      </span>
    </span>
  );
}
