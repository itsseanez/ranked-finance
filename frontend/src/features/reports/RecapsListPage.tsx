import { ChevronRight } from "lucide-react";
import { useId, type ReactNode } from "react";
import { Link } from "react-router";
import { PageSubtitle } from "@/components/PageSubtitle";
import { PageTitle } from "@/components/PageTitle";
import { badge, card } from "@/components/styles";
import { useRecapsList } from "@/features/reports/api";
import { formatYear } from "@/features/reports/period";
import { BackLink } from "@/features/reports/RecapPage";
import { ScopeSwitch } from "@/features/reports/ScopeSwitch";
import { text } from "@/features/reports/text";
import { useReportScope } from "@/features/reports/useReportScope";
import { messageFor } from "@/lib/errors";
import { formatMonth } from "@/lib/money";

function RecapLink({ to, children }: { to: string; children: ReactNode }) {
  return (
    <li>
      <Link
        to={to}
        className={`${card} flex items-center gap-3 px-4 py-3 text-[15px] font-medium hover:bg-ink/5 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent`}
      >
        {children}
        <ChevronRight aria-hidden className="ml-auto size-4 text-ink/70" />
      </Link>
    </li>
  );
}

const grid = "grid gap-3 sm:grid-cols-2 xl:grid-cols-3";

function List({ title, children }: { title: string; children: ReactNode }) {
  const id = useId();
  return (
    <section aria-labelledby={id} className="flex flex-col gap-3">
      <h2 id={id} className="text-base font-semibold">
        {title}
      </h2>
      {children}
    </section>
  );
}

/** Every recap there is (`/reports/recaps`): the years, then the complete months under their year. */
export function RecapsListPage() {
  const t = text.recaps;
  const { scope, setScope, ready, showSwitch, withScope } = useReportScope();
  const list = useRecapsList(scope, ready);
  const years = list.data?.years ?? [];
  const months = list.data?.months ?? [];
  // Newest first already, so the years come out in that order too.
  const byYear = [...new Set(months.map((m) => m.slice(0, 4)))].map(
    (year) => [year, months.filter((m) => m.startsWith(year))] as const,
  );
  return (
    <div className="flex flex-col gap-6">
      <BackLink to={withScope("/reports")}>{t.back}</BackLink>
      <header className="flex flex-wrap items-center justify-between gap-x-6 gap-y-3">
        <div>
          <PageTitle>{t.title}</PageTitle>
          <PageSubtitle>{t.subtitle}</PageSubtitle>
        </div>
        {showSwitch && (
          <div className="print:hidden">
            <ScopeSwitch value={scope} onChange={setScope} />
          </div>
        )}
      </header>
      {list.isError ? (
        <p role="alert" className="text-[15px] text-ink/70">
          {t.listFailed} {messageFor(list.error)}
        </p>
      ) : !list.data ? (
        <p className="text-sm text-ink/70">{t.loading}</p>
      ) : years.length === 0 && months.length === 0 ? (
        <p className={`${card} px-5 py-4 text-[15px] text-ink/70`}>{t.empty}</p>
      ) : (
        <div
          aria-busy={list.isPlaceholderData}
          className={`flex flex-col gap-8 transition-opacity motion-reduce:transition-none ${list.isPlaceholderData ? "opacity-60" : ""}`}
        >
          {years.length > 0 && (
            <List title={t.yearsHeading}>
              <ul className={grid}>
                {years.map(({ year, yearToDate }) => (
                  <RecapLink
                    key={year}
                    to={withScope(`/reports/recaps/yearly/${year}`)}
                  >
                    {formatYear(String(year))}{" "}
                    {yearToDate && (
                      <span className={`${badge} border-line text-ink/70`}>
                        {t.yearToDate}
                      </span>
                    )}
                  </RecapLink>
                ))}
              </ul>
            </List>
          )}
          {byYear.length > 0 && (
            <List title={t.monthsHeading}>
              {byYear.map(([year, own]) => (
                <div key={year} className="flex flex-col gap-2">
                  <h3 className="text-sm font-medium text-ink/70">
                    {formatYear(year)}
                  </h3>
                  <ul className={grid}>
                    {own.map((month) => (
                      <RecapLink
                        key={month}
                        to={withScope(`/reports/recaps/monthly/${month}`)}
                      >
                        {formatMonth(month)}
                      </RecapLink>
                    ))}
                  </ul>
                </div>
              ))}
            </List>
          )}
        </div>
      )}
    </div>
  );
}
