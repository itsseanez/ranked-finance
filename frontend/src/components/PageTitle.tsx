import type { ReactNode } from "react";

/** Every page's heading, so they all match: 28px, bold on phones and semibold from 900px. */
export function PageTitle({
  children,
  className = "",
}: {
  children: ReactNode;
  className?: string;
}) {
  return (
    <h1
      className={`text-[28px] leading-tight font-bold min-[900px]:font-semibold ${className}`}
    >
      {children}
    </h1>
  );
}
