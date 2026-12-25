import { useId, type ReactNode } from "react";
import { card } from "@/components/styles";
import type { SectionFrame } from "@/features/reports/SectionCard";

/**
 * The card for a peer section (How you compare, Debt, Savings & assets): a heading, an optional
 * line under it, and the content. It has one view, so no view switch, and no CSV export: these
 * figures don't follow the report's period or filters. Its tables print with it like any other.
 */
export function PeerSectionCard({
  title,
  subtitle,
  frame,
  children,
}: {
  title: string;
  subtitle?: ReactNode;
  frame?: SectionFrame;
  children: ReactNode;
}) {
  const headingId = useId();
  return (
    <section
      aria-labelledby={headingId}
      className={`${card} @container flex min-w-0 flex-col gap-5 p-5 sm:p-6 print:border-0 print:p-0`}
    >
      <div className="flex flex-wrap items-center justify-between gap-3 print:break-after-avoid">
        <div className="flex min-w-0 items-center gap-1">
          {frame?.dragHandle}
          <div className="min-w-0">
            <h2 id={headingId} className="text-lg font-semibold">
              {title}
            </h2>
            {subtitle && <p className="text-sm text-ink/70">{subtitle}</p>}
          </div>
        </div>
        <div className="print:hidden">{frame?.menu}</div>
      </div>
      {children}
    </section>
  );
}
