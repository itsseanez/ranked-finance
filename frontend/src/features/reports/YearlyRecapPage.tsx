import { Link, useParams } from "react-router";
import { categoryLook } from "@/components/category-icons";
import { badge } from "@/components/styles";
import {
  useYearlyRecap,
  yearlyRecapCsvUrl,
  type YearlyRecap,
} from "@/features/reports/api";
import { categoryNames, nameIn } from "@/features/reports/category-names";
import { DataTable, drillButton } from "@/features/reports/DataTable";
import { incomeSpendingRows } from "@/features/reports/income-spending-rows";
import { IncomeSpendingChart } from "@/features/reports/IncomeSpendingChart";
import { formatYear } from "@/features/reports/period";
import { RecapLegendSection } from "@/features/reports/RecapLegendSection";
import { RecapNetWorthSection } from "@/features/reports/RecapNetWorthSection";
import { RecapPage } from "@/features/reports/RecapPage";
import { RecapRankSection } from "@/features/reports/RecapRankSection";
import { RecapSection } from "@/features/reports/RecapSection";
import { RecapSummarySection } from "@/features/reports/RecapSummarySection";
import { RecapTagsSection } from "@/features/reports/RecapTagsSection";
import { barRows } from "@/features/reports/spending-chart";
import { BarList } from "@/features/reports/SpendingSection";
import { signedPercent, text } from "@/features/reports/text";
import { useReportScope } from "@/features/reports/useReportScope";
import { useCategories } from "@/lib/categories";
import { formatDate, formatMoney, formatMonth } from "@/lib/money";

/** Each category group's spending against the year before. */
function Groups({
  groups,
  nameOf,
  currency,
  period,
  previousName,
}: {
  groups: NonNullable<YearlyRecap["groups"]>;
  nameOf: (key: string | undefined) => string;
  currency: string;
  period: string;
  /** Null with no earlier year to compare with. */
  previousName: string | null;
}) {
  const t = text.recaps.groups;
  const money = (v: string | undefined, signed = false) =>
    formatMoney(v ?? "0", currency, { cents: true, signed });
  // The server's own share, so the bars and the table never disagree.
  const shares = new Map(groups.map((g) => [g.key, g.share]));
  const bars = barRows(groups);
  return (
    <RecapSection
      newPage
      title={t.title}
      views={[
        {
          value: "bars",
          label: text.spending.bars,
          content:
            bars.length === 0 ? (
              <p className="text-sm text-ink/70">{t.empty}</p>
            ) : (
              <div className="flex flex-col gap-3">
                <BarList
                  label={text.spending.barsLabel}
                  items={bars.map((row) => {
                    const share = shares.get(row.key);
                    return {
                      id: row.key,
                      name: nameOf(row.key),
                      amount: money(row.amount),
                      detail:
                        row.cents < 0
                          ? text.spending.netRefund
                          : share == null
                            ? undefined
                            : text.percent(share),
                      width: row.width,
                      previousWidth: row.previousWidth,
                      picture: categoryLook(row.key).picture,
                      color: categoryLook(row.key).color,
                      negative: row.cents < 0,
                    };
                  })}
                />
                {previousName && (
                  <p className="text-sm text-ink/70">{t.key(previousName)}</p>
                )}
              </div>
            ),
        },
        {
          value: "table",
          label: text.section.table,
          content: (
            <DataTable
              caption={t.title}
              head={[
                { value: t.group },
                { value: period, numeric: true },
                ...(previousName
                  ? [
                      { value: previousName, numeric: true },
                      { value: t.change, numeric: true },
                      { value: t.percent, numeric: true },
                    ]
                  : []),
                { value: t.share, numeric: true },
              ]}
              rows={groups.map((g) => [
                { value: nameOf(g.key) },
                { value: money(g.amount), numeric: true },
                ...(previousName
                  ? [
                      { value: money(g.previous), numeric: true },
                      { value: money(g.change, true), numeric: true },
                      { value: signedPercent(g.percentChange), numeric: true },
                    ]
                  : []),
                {
                  value:
                    g.share == null
                      ? text.recaps.noValue
                      : text.percent(g.share),
                  numeric: true,
                },
              ])}
            />
          ),
        },
      ]}
    />
  );
}

/** Income, spending, and the savings rate month by month, with the best and lowest months named. */
function Months({
  recap,
  currency,
  path,
}: {
  recap: YearlyRecap;
  currency: string;
  path: (month: string) => string;
}) {
  const t = text.recaps.months;
  const is = text.incomeSpending;
  const months = recap.months ?? [];
  const rows = incomeSpendingRows(
    months.map((m) => ({ ...m, start: `${m.month}-01` })),
    "month",
    currency,
  );
  const rateOf = (month: string) =>
    rows[months.findIndex((m) => m.month === month)]?.shown.rate ??
    text.recaps.noValue;
  const callouts = [
    { label: t.best, month: recap.bestMonth },
    { label: t.worst, month: recap.worstMonth },
  ].filter((c): c is { label: string; month: string } => !!c.month);
  const pill = `${badge} border-line text-ink/70`;
  return (
    <RecapSection
      title={t.title}
      views={[
        {
          value: "chart",
          label: text.section.chart,
          content:
            rows.length === 0 ? (
              <p className="text-sm text-ink/70">{t.empty}</p>
            ) : (
              <div className="flex flex-col gap-4">
                {callouts.length > 0 && (
                  <dl className="flex flex-wrap gap-x-8 gap-y-3">
                    {callouts.map(({ label, month }) => (
                      <div key={label}>
                        <dt className="text-sm text-ink/70">{label}</dt>
                        <dd className="text-[15px] font-semibold">
                          {t.callout(formatMonth(month), rateOf(month))}
                        </dd>
                      </div>
                    ))}
                  </dl>
                )}
                <IncomeSpendingChart
                  rows={rows}
                  unit="month"
                  currency={currency}
                />
              </div>
            ),
        },
        {
          value: "table",
          label: text.section.table,
          content: (
            <DataTable
              caption={t.title}
              head={[
                { value: t.month },
                { value: is.income, numeric: true },
                { value: is.spending, numeric: true },
                { value: is.saved, numeric: true },
                { value: is.savingsRate, numeric: true },
              ]}
              rows={months.map((m, i) => [
                {
                  value: (
                    <span className="flex items-center gap-2">
                      {m.hasRecap && m.month ? (
                        <Link
                          to={path(m.month)}
                          aria-label={t.open(rows[i].label)}
                          className={`${drillButton} underline print:no-underline`}
                        >
                          {rows[i].label}
                        </Link>
                      ) : (
                        rows[i].label
                      )}
                      {m.month && m.month === recap.bestMonth && (
                        <span className={pill}>{t.best}</span>
                      )}
                      {m.month && m.month === recap.worstMonth && (
                        <span className={pill}>{t.worst}</span>
                      )}
                      {m.complete === false && (
                        <span className={pill}>{t.soFar}</span>
                      )}
                    </span>
                  ),
                },
                { value: rows[i].shown.income, numeric: true },
                { value: rows[i].shown.spending, numeric: true },
                { value: rows[i].shown.saved, numeric: true },
                { value: rows[i].shown.rate, numeric: true },
              ])}
            />
          ),
        },
      ]}
    />
  );
}

/** One year looked back on (`/reports/recaps/yearly/2026`); this year runs to today. */
export function YearlyRecapPage() {
  const { year = "" } = useParams();
  const scope = useReportScope();
  const query = useYearlyRecap(year, scope.scope, scope.ready);
  const recap = query.data;
  const nameOf = nameIn(categoryNames(useCategories().data ?? []));
  const currency = recap?.currency ?? "USD";
  const path = (to: number) => scope.withScope(`/reports/recaps/yearly/${to}`);
  const valid = /^\d{4}$/.test(year);
  const period = valid ? formatYear(year) : year;
  const lastYear = valid ? formatYear(String(Number(year) - 1)) : "";
  // This year so far compares with the same days of last year, never with all of it.
  const previousName = recap?.yearToDate
    ? text.recaps.summary.sameDays(lastYear)
    : lastYear;
  const step = (to: number | undefined, label: (period: string) => string) =>
    to ? { to: path(to), label: label(formatYear(String(to))) } : null;
  return (
    <RecapPage
      scope={scope}
      period={period}
      covers={
        recap?.from && recap.to
          ? text.page.covers(formatDate(recap.from), formatDate(recap.to))
          : null
      }
      yearToDate={recap?.yearToDate}
      previous={step(recap?.previousYear, text.recaps.previous)}
      next={step(recap?.nextYear, text.recaps.next)}
      reportsPath={`/reports?period=year&at=${year}`}
      csvUrl={yearlyRecapCsvUrl(year, scope.scope)}
      query={{
        error: query.error,
        loaded: recap !== undefined,
        stale: query.isPlaceholderData,
      }}
    >
      {recap && (
        <>
          <RecapRankSection
            line={recap.rank ?? {}}
            to={recap.to ?? ""}
            householdNote={scope.showSwitch && scope.scope === "me"}
            rankAtStart={recap.rankAtStart ?? null}
            currency={currency}
          />
          <RecapSummarySection
            summary={recap.summary ?? {}}
            previousName={previousName}
            currency={currency}
          />
          <RecapNetWorthSection netWorth={recap.netWorth} currency={currency} />
          <RecapLegendSection
            legend={recap.legend}
            householdNote={scope.showSwitch && scope.scope === "me"}
            currency={currency}
          />
          <Groups
            groups={recap.groups ?? []}
            nameOf={nameOf}
            currency={currency}
            period={period}
            previousName={recap.previousFrom ? previousName : null}
          />
          <Months
            recap={recap}
            currency={currency}
            path={(month) =>
              scope.withScope(`/reports/recaps/monthly/${month}`)
            }
          />
          <RecapTagsSection
            title={text.recaps.tags.topTitle}
            tags={recap.tags ?? []}
            currency={currency}
            withScope={scope.withScope}
          />
        </>
      )}
    </RecapPage>
  );
}
