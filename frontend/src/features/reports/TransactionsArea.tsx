import { X } from "lucide-react";
import type { DrillTarget } from "@/features/reports/api";
import type { Drill } from "@/features/reports/drill";
import { ReportTransactions } from "@/features/reports/ReportTransactions";
import { text } from "@/features/reports/text";
import { TransactionSummary } from "@/features/reports/TransactionSummary";
import type { ReportParams } from "@/features/reports/url-state";

/**
 * The transactions behind a report tab or a tag's page, with their Summary beside them (above on
 * phones). `drill` is what a chart click narrowed them to, shown as a chip that clears it.
 */
export function TransactionsArea({
  headingId,
  heading = text.transactions.heading,
  params,
  flow,
  drill,
  onClearDrill,
  currency,
  enabled = true,
}: {
  /** The heading's id: a chart click scrolls to it and focuses it. */
  headingId: string;
  heading?: string;
  params: ReportParams;
  flow: DrillTarget["flow"];
  drill: Drill | null;
  onClearDrill: () => void;
  currency: string;
  enabled?: boolean;
}) {
  return (
    <div className="@container">
      <div className="grid grid-cols-1 items-start gap-x-6 gap-y-3 @3xl:grid-cols-[minmax(0,1fr)_20rem] print:block">
        {/* First in the DOM so phones and screen readers meet Summary first; right side aligned with the transactions list when wide. Below 900px the sticky phone bar is 56px tall, so keep a larger top offset there. */}
        <div className="top-20 mb-3 min-[900px]:top-6 @3xl:sticky @3xl:col-start-2 @3xl:row-start-2 @3xl:mb-0 print:static print:mb-0">
          <TransactionSummary
            params={drill?.params ?? params}
            target={drill?.target ?? { flow }}
            currency={currency}
            subtitle={drill?.title}
            enabled={enabled}
          />
        </div>
        <div className="flex flex-wrap items-center gap-3 @3xl:col-span-full @3xl:row-start-1 print:hidden">
          <h2
            id={headingId}
            tabIndex={-1}
            className="scroll-mt-20 rounded-lg text-lg font-semibold focus-visible:outline-2 focus-visible:outline-offset-4 focus-visible:outline-accent"
          >
            {heading}
          </h2>
          {drill && (
            <button
              type="button"
              onClick={onClearDrill}
              aria-label={text.transactions.removeNarrowing(drill.title)}
              className="inline-flex h-8 max-w-64 items-center gap-1.5 rounded-full border border-accent/40 bg-accent-tint pr-2 pl-3 text-[13px] font-medium text-accent hover:border-accent focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent"
            >
              <span className="truncate">{drill.title}</span>
              <X className="size-3.5 shrink-0" aria-hidden />
            </button>
          )}
        </div>
        <section
          aria-labelledby={headingId}
          className="min-w-0 @3xl:col-start-1 @3xl:row-start-2 print:hidden"
        >
          <ReportTransactions
            params={drill?.params ?? params}
            target={drill?.target ?? { flow }}
            currency={currency}
            enabled={enabled}
          />
        </section>
      </div>
    </div>
  );
}
