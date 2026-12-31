import { ChevronLeft, ChevronRight, Download, Printer } from "lucide-react";
import type { ReactNode } from "react";
import { Link } from "react-router";
import { PageSubtitle } from "@/components/PageSubtitle";
import { PageTitle } from "@/components/PageTitle";
import { badge, toolbarButton } from "@/components/styles";
import { ScopeSwitch } from "@/features/reports/ScopeSwitch";
import { text } from "@/features/reports/text";
import type { useReportScope } from "@/features/reports/useReportScope";
import { ApiError } from "@/lib/api-client";
import { messageFor } from "@/lib/errors";

type Step = { to: string; label: string } | null;

export function BackLink({ to, children }: { to: string; children: string }) {
  return (
    <Link
      to={to}
      className="inline-flex items-center gap-2 self-start rounded-lg text-[15px] font-medium focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent print:hidden"
    >
      <ChevronLeft className="size-4" aria-hidden />
      {children}
    </Link>
  );
}

/** A step to the recap before or after; the arrow stays in place, dimmed, when there is none. */
function StepLink({ step, forward }: { step: Step; forward?: boolean }) {
  const Icon = forward ? ChevronRight : ChevronLeft;
  const look = `${toolbarButton} w-10 px-0`;
  return step ? (
    <Link to={step.to} aria-label={step.label} className={look}>
      <Icon className="size-4" aria-hidden />
    </Link>
  ) : (
    <span aria-hidden className={`${look} pointer-events-none opacity-40`}>
      <Icon className="size-4" />
    </span>
  );
}

/**
 * The frame both recaps share: the way back, the title with its dates, the actions, and the page's
 * loading and failed states. `children` are the sections.
 */
export function RecapPage({
  scope,
  period,
  covers,
  yearToDate = false,
  previous,
  next,
  reportsPath,
  csvUrl,
  query,
  children,
}: {
  scope: ReturnType<typeof useReportScope>;
  /** "November 2026" or "2026". */
  period: string;
  covers: string | null;
  yearToDate?: boolean;
  previous: Step;
  next: Step;
  reportsPath: string;
  csvUrl: string;
  query: { error: unknown; loaded: boolean; stale: boolean };
  children: ReactNode;
}) {
  const t = text.recaps;
  const { error } = query;
  return (
    <div className="flex flex-col gap-6 print:gap-4">
      <BackLink to={scope.withScope("/reports/recaps")}>{t.backToAll}</BackLink>
      {error ? (
        <p role="alert" className="text-[15px] text-ink/70">
          {error instanceof ApiError && error.status === 400
            ? t.unavailable
            : `${t.failed} ${messageFor(error)}`}
        </p>
      ) : !query.loaded ? (
        <p className="text-sm text-ink/70">{t.loadingOne}</p>
      ) : (
        <>
          <header className="flex flex-wrap items-center justify-between gap-x-6 gap-y-3">
            <div className="min-w-0">
              <div className="flex flex-wrap items-center gap-3">
                <PageTitle>{t.titleFor(period)}</PageTitle>
                {yearToDate && (
                  <span className={`${badge} border-line text-ink/70`}>
                    {t.yearToDate}
                  </span>
                )}
              </div>
              {covers && <PageSubtitle>{covers}</PageSubtitle>}
              {scope.scope === "me" && (
                <p className="hidden text-sm print:block">
                  {text.print.justMe}
                </p>
              )}
            </div>
            <div className="flex flex-wrap items-center gap-2 print:hidden">
              <StepLink step={previous} />
              <StepLink step={next} forward />
              {scope.showSwitch && (
                <ScopeSwitch value={scope.scope} onChange={scope.setScope} />
              )}
              <Link to={scope.withScope(reportsPath)} className={toolbarButton}>
                {t.openInReports}
              </Link>
              <a
                href={csvUrl}
                download
                aria-label={t.exportLabel(period)}
                className={toolbarButton}
              >
                <Download className="size-4" aria-hidden />
                {text.section.exportCsv}
              </a>
              <button
                type="button"
                onClick={() => window.print()}
                className={toolbarButton}
              >
                <Printer className="size-4" aria-hidden />
                {text.print.button}
              </button>
            </div>
          </header>
          <div
            aria-busy={query.stale}
            className={`flex flex-col gap-6 transition-opacity motion-reduce:transition-none print:gap-4 ${query.stale ? "opacity-60" : ""}`}
          >
            {children}
          </div>
        </>
      )}
    </div>
  );
}
