import type { ReactNode } from "react";

/**
 * The element a link scrolls to and focuses: focusable from code only. It takes no room when its
 * card draws nothing (no peers to compare with).
 */
export function CardSlot({
  id,
  children,
}: {
  id: string;
  children: ReactNode;
}) {
  return (
    <div
      id={id}
      tabIndex={-1}
      className="min-w-0 scroll-mt-20 rounded-2xl empty:hidden focus-visible:outline-2 focus-visible:outline-offset-4 focus-visible:outline-accent"
    >
      {children}
    </div>
  );
}
