import type { ReactNode } from "react";

/** The line under a page's title, so every page matches: 15px, muted, 4px below the title. */
export function PageSubtitle({
  children,
  className = "",
}: {
  children: ReactNode;
  className?: string;
}) {
  return (
    <p className={`mt-1 text-[15px] text-ink/70 ${className}`}>{children}</p>
  );
}
