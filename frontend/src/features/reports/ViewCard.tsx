import { useId, useState, type ReactNode } from "react";
import { SegmentedControl } from "@/components/SegmentedControl";
import { card } from "@/components/styles";
import type { SectionView } from "@/features/reports/SectionCard";
import { text } from "@/features/reports/text";

/**
 * A card inside a section (Spending's Where it went, Top merchants, Spending pace): an h3 that
 * labels it and, when given `views`, its own switch (Bars / Donut / Table). Like SectionCard, print
 * follows a chart view with the card's table view, so every chart prints its numbers. Without
 * `views` it shows `children`.
 */
export function ViewCard({
  title,
  heading: Heading = "h3",
  views,
  view: controlled,
  onViewChange,
  children,
}: {
  title: string;
  /** h2 on a page where the card is a section of its own (a tag's page). */
  heading?: "h2" | "h3";
  views?: SectionView[];
  view?: string;
  onViewChange?: (view: string) => void;
  children?: ReactNode;
}) {
  const headingId = useId();
  const [local, setLocal] = useState(views?.[0]?.value);
  const current = controlled ?? local;
  const setView = onViewChange ?? setLocal;
  const shown = views?.find((v) => v.value === current) ?? views?.[0];
  const printTable =
    shown && shown.value !== "table"
      ? views?.find((v) => v.value === "table")?.content
      : null;
  return (
    <section
      aria-labelledby={headingId}
      className={`${card} flex min-w-0 flex-col gap-4 p-5 sm:p-6 print:border-0 print:p-0`}
    >
      <div className="flex flex-wrap items-center justify-between gap-3 print:break-after-avoid">
        <Heading id={headingId} className="text-base font-semibold">
          {title}
        </Heading>
        {views && current != null && (
          <div className="print:hidden">
            <SegmentedControl
              legend={text.section.view(title)}
              value={current}
              onChange={setView}
              options={views.map(({ value, label }) => ({ value, label }))}
            />
          </div>
        )}
      </div>
      <div className="min-w-0">{shown ? shown.content : children}</div>
      {printTable && (
        <div data-print-table className="hidden min-w-0 print:block">
          {printTable}
        </div>
      )}
    </section>
  );
}
