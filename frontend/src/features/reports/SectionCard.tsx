import { Download } from "lucide-react";
import { useId, useState, type ReactNode } from "react";
import { SegmentedControl } from "@/components/SegmentedControl";
import { card, textLink } from "@/components/styles";
import { reportCsvUrl, type ReportSection } from "@/features/reports/api";
import { useReportParams } from "@/features/reports/url-state";
import { text } from "@/features/reports/text";

type View = "chart" | "table";

/**
 * One report section: a heading, a Chart / Table switch, and an Export CSV link. The table is the
 * chart's data in rows, so every chart has a table behind it.
 */
export function SectionCard({
  title,
  chart,
  table,
  csvSection,
  note,
}: {
  title: string;
  chart: ReactNode;
  table: ReactNode;
  csvSection: ReportSection;
  /** A line under the content, e.g. that filters don't apply. */
  note?: ReactNode;
}) {
  const headingId = useId();
  const [view, setView] = useState<View>("chart");
  const [params] = useReportParams();
  return (
    <section
      aria-labelledby={headingId}
      data-section={csvSection}
      className={`${card} flex min-w-0 flex-col gap-5 p-5 sm:p-6`}
    >
      <div className="flex flex-wrap items-center justify-between gap-3">
        <h2 id={headingId} className="text-lg font-semibold">
          {title}
        </h2>
        <div className="flex flex-wrap items-center gap-4">
          <SegmentedControl
            legend={text.section.view(title)}
            value={view}
            onChange={setView}
            options={[
              { value: "chart", label: text.section.chart },
              { value: "table", label: text.section.table },
            ]}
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
      <div className="min-w-0">{view === "chart" ? chart : table}</div>
      {note && <p className="text-sm text-ink/70">{note}</p>}
    </section>
  );
}
