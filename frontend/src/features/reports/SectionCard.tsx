import { Download } from "lucide-react";
import { useId, useState, type ReactNode } from "react";
import { SegmentedControl } from "@/components/SegmentedControl";
import { card, textLink } from "@/components/styles";
import { reportCsvUrl, type ReportSection } from "@/features/reports/api";
import { useReportParams } from "@/features/reports/url-state";
import { text } from "@/features/reports/text";

/** What the page hands each section so its view can be controlled. */
export type SectionFrame = {
  view?: string;
  onViewChange?: (view: string) => void;
  /** Views of cards inside the section, card key to view (Spending: `merchants`). */
  cardViews?: Record<string, string>;
  onCardViewChange?: (card: string, view: string) => void;
};

export type SectionView = { value: string; label: string; content: ReactNode };

/**
 * One report section: a heading, a view switch, and an Export CSV link. By default the switch is
 * Chart / Table; a section can pass its own `views` instead (Spending: Bars / Donut / Table), and
 * may control which one shows. Every section keeps a table, so every chart has its data in rows;
 * print shows the table after the chart even when the chart is the view on screen.
 */
export function SectionCard({
  title,
  subtitle,
  chart,
  table,
  views,
  view: controlled,
  onViewChange,
  csvSection,
  note,
  printTable: printOverride,
  peer,
  extraControls,
}: {
  title: string;
  /** A few words under the title, e.g. how the chart is split. */
  subtitle?: string;
  chart?: ReactNode;
  table?: ReactNode;
  views?: SectionView[];
  view?: string;
  onViewChange?: (view: string) => void;
  csvSection: ReportSection;
  /** A line under the content, e.g. that filters don't apply. */
  note?: ReactNode;
  /** A shorter table for paper, printed in place of the Table view (Net worth: not one row a day). */
  printTable?: ReactNode;
  /** The peer comparison under every view (it doesn't follow the view, period, or filters). */
  peer?: ReactNode;
  /** More controls in the header, before the view switch (Income: By category / By payer). */
  extraControls?: ReactNode;
}) {
  const headingId = useId();
  const options = views ?? [
    { value: "chart", label: text.section.chart, content: chart },
    { value: "table", label: text.section.table, content: table },
  ];
  const [local, setLocal] = useState(options[0].value);
  const view = controlled ?? local;
  const setView = onViewChange ?? setLocal;
  const shown = options.find((o) => o.value === view) ?? options[0];
  // Print follows each chart with its table, whichever view is on screen; a section's own print
  // table replaces the Table view on paper.
  const printTable =
    printOverride ??
    (shown.value === "table"
      ? null
      : options.find((o) => o.value === "table")?.content);
  const hideOnPrint = printOverride != null && shown.value === "table";
  const [params] = useReportParams();
  return (
    <section
      aria-labelledby={headingId}
      data-section={csvSection}
      className={`${card} @container flex min-w-0 flex-col gap-5 p-5 sm:p-6 print:border-0 print:p-0`}
    >
      {/* Print: a section taller than the page splits across pages, but its heading stays with
          what follows, and charts and table rows are never cut (see styles/theme.css). */}
      <div className="flex flex-wrap items-center justify-between gap-3 print:break-after-avoid">
        <div>
          <h2 id={headingId} className="text-lg font-semibold">
            {title}
          </h2>
          {subtitle && <p className="text-sm text-ink/70">{subtitle}</p>}
        </div>
        <div className="flex flex-wrap items-center gap-4 print:hidden">
          {extraControls}
          <SegmentedControl
            legend={text.section.view(title)}
            value={view}
            onChange={setView}
            options={options.map(({ value, label }) => ({ value, label }))}
          />
          <a
            href={reportCsvUrl(csvSection, params)}
            download
            aria-label={text.section.exportCsvLabel(title)}
            className={`${textLink} inline-flex items-center gap-1.5`}
          >
            <Download className="size-4" aria-hidden />
            {text.section.exportCsv}
          </a>
        </div>
      </div>
      <div className={`min-w-0 ${hideOnPrint ? "print:hidden" : ""}`}>
        {shown.content}
      </div>
      {printTable && (
        <div data-print-table className="hidden min-w-0 print:block">
          {printTable}
        </div>
      )}
      {note && <p className="text-sm text-ink/70">{note}</p>}
      {peer}
    </section>
  );
}
