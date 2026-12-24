import { useId } from "react";
import { card } from "@/components/styles";
import type { SectionProps } from "@/features/reports/drill";

/** A peer section's card with its title only; the compare, debt, and assets content fills it in. */
export function PeerSectionPlaceholder({
  title,
  frame,
}: Pick<SectionProps, "frame"> & { title: string }) {
  const headingId = useId();
  return (
    <section
      aria-labelledby={headingId}
      className={`${card} flex min-w-0 flex-col gap-5 p-5 sm:p-6 print:border-0 print:p-0`}
    >
      <div className="flex flex-wrap items-center justify-between gap-3 print:break-after-avoid">
        <div className="flex items-center gap-1">
          {frame?.dragHandle}
          <h2 id={headingId} className="text-lg font-semibold">
            {title}
          </h2>
        </div>
        <div className="print:hidden">{frame?.menu}</div>
      </div>
    </section>
  );
}
