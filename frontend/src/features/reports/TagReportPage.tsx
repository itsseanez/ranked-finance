import { ChevronLeft, Download, Printer } from "lucide-react";
import { useCallback, useId, useMemo, useState } from "react";
import { Link, useParams, useSearchParams } from "react-router";
import {
  Bar,
  BarChart,
  CartesianGrid,
  ResponsiveContainer,
  Tooltip,
  XAxis,
  YAxis,
} from "recharts";
import { PageSubtitle } from "@/components/PageSubtitle";
import { PageTitle } from "@/components/PageTitle";
import { SegmentedControl } from "@/components/SegmentedControl";
import { card, toolbarButton } from "@/components/styles";
import { TagDot } from "@/components/TagChip";
import {
  tagReportCsvUrl,
  useTagReport,
  type TagReport,
} from "@/features/reports/api";
import { categoryNames, nameIn } from "@/features/reports/category-names";
import { ChartLegend } from "@/features/reports/ChartLegend";
import {
  ACCENT,
  GAIN,
  LINE,
  tick,
  tooltipStyle,
} from "@/features/reports/chart-style";
import { DataTable, drillButton } from "@/features/reports/DataTable";
import {
  bucketFlowDrill,
  type Drill,
  type OnDrill,
} from "@/features/reports/drill";
import { goToSection } from "@/features/reports/peer-figures";
import {
  GroupBars,
  GroupsTable,
  MerchantBars,
  MerchantsTable,
} from "@/features/reports/SpendingSection";
import { text } from "@/features/reports/text";
import { byPlottedValue } from "@/features/reports/tooltip-order";
import { TransactionsArea } from "@/features/reports/TransactionsArea";
import {
  NO_FILTERS,
  rememberedScope,
  rememberScope,
  scopeOf,
  type ReportParams,
  type ReportScope,
} from "@/features/reports/url-state";
import { ViewCard } from "@/features/reports/ViewCard";
import { ApiError } from "@/lib/api-client";
import { useCanEdit } from "@/lib/can-edit";
import { useCategories } from "@/lib/categories";
import { messageFor } from "@/lib/errors";
import { useIsOnePerson } from "@/lib/household-size";
import { useMe } from "@/lib/me";
import {
  formatDate,
  formatMoney,
  formatMoneyCompact,
  formatMonth,
  formatShortMonth,
} from "@/lib/money";

type Totals = NonNullable<TagReport["sinceFirst"]>;
type Month = NonNullable<TagReport["monthlyTrend"]>[number];

const isZero = (amount: string | undefined) => Number(amount ?? "0") === 0;

/** One headline total: what was spent, then income and net when the tag has any income. */
function Total({
  label,
  totals,
  currency,
  showIncome,
}: {
  label: string;
  totals: Totals | undefined;
  currency: string;
  showIncome: boolean;
}) {
  const money = (amount: string | undefined, signed = false) =>
    formatMoney(amount ?? "0", currency, { cents: true, signed });
  return (
    <div className="flex flex-col gap-1 bg-card p-5 print:p-2">
      <dt className="text-sm text-ink/70">{label}</dt>
      <dd className="text-2xl font-semibold tabular-nums">
        {money(totals?.spending)}
        <span className="ml-1.5 text-sm font-normal text-ink/70">
          {text.tag.spent}
        </span>
      </dd>
      {showIncome && (
        <dd className="flex flex-wrap gap-x-4 text-sm text-ink/70 tabular-nums">
          <span>
            {text.tag.income} {money(totals?.income)}
          </span>
          <span>
            {text.tag.net} {money(totals?.net, true)}
          </span>
        </dd>
      )}
    </div>
  );
}

/** Spending per month, with income beside it when the tag has any. */
function Trend({
  months,
  currency,
  showIncome,
}: {
  months: Month[];
  currency: string;
  showIncome: boolean;
}) {
  const data = months.map((m) => ({
    month: m.month ?? "",
    spending: Number(m.spending ?? 0),
    income: Number(m.income ?? 0),
    shown: {
      spending: formatMoney(m.spending ?? "0", currency, { cents: true }),
      income: formatMoney(m.income ?? "0", currency, { cents: true }),
    },
  }));
  return (
    <div className="flex flex-col gap-3">
      {showIncome && (
        <ChartLegend
          items={[
            { label: text.tag.spending, color: ACCENT },
            { label: text.tag.income, color: GAIN },
          ]}
        />
      )}
      <figure
        aria-label={
          showIncome ? text.tag.trendLabelIncome : text.tag.trendLabel
        }
        className="h-64"
      >
        <ResponsiveContainer width="100%" height="100%">
          <BarChart
            data={data}
            margin={{ top: 8, right: 4, bottom: 0, left: 0 }}
            barGap={2}
          >
            <CartesianGrid vertical={false} stroke={LINE} />
            <XAxis
              dataKey="month"
              tickFormatter={(month: string) => formatShortMonth(month)}
              tick={tick}
              stroke={LINE}
              minTickGap={16}
              interval="equidistantPreserveStart"
            />
            <YAxis
              tickFormatter={(v: number) => formatMoneyCompact(v, currency)}
              tick={tick}
              stroke={LINE}
              width={64}
            />
            <Tooltip
              {...tooltipStyle}
              itemSorter={byPlottedValue()}
              labelFormatter={(month) => formatMonth(String(month))}
              formatter={(_value, name, item) => {
                const { shown } = item.payload as (typeof data)[number];
                return name === "income"
                  ? [shown.income, text.tag.income]
                  : [shown.spending, text.tag.spending];
              }}
            />
            <Bar
              dataKey="spending"
              name="spending"
              fill={ACCENT}
              radius={[3, 3, 0, 0]}
              isAnimationActive={false}
            />
            {showIncome && (
              <Bar
                dataKey="income"
                name="income"
                fill={GAIN}
                radius={[3, 3, 0, 0]}
                isAnimationActive={false}
              />
            )}
          </BarChart>
        </ResponsiveContainer>
      </figure>
    </div>
  );
}

/** The trend's numbers, newest month first; an amount opens its transactions. */
function TrendTable({
  months,
  currency,
  showIncome,
  params,
  today,
  onDrill,
}: {
  months: Month[];
  currency: string;
  showIncome: boolean;
  params: ReportParams;
  today: string;
  onDrill: OnDrill;
}) {
  const cell = (month: Month, flow: "spending" | "income") => {
    const key = month.month ?? "";
    const [year, number] = key.split("-").map(Number);
    // Day 0 of the next month is this month's last day.
    const end = new Date(Date.UTC(year, number, 0)).toISOString().slice(0, 10);
    const amount = formatMoney(month[flow] ?? "0", currency, { cents: true });
    const title = text.drill.inPeriod(text.tag[flow], formatMonth(key));
    return {
      numeric: true,
      value: (
        <button
          type="button"
          className={drillButton}
          aria-label={text.spending.drill(title)}
          onClick={() =>
            onDrill(
              bucketFlowDrill(
                params,
                { start: `${key}-01`, end },
                today,
                flow,
                {
                  title,
                  total: amount,
                },
              ),
            )
          }
        >
          {amount}
        </button>
      ),
    };
  };
  return (
    <DataTable
      caption={text.tag.trend}
      head={[
        { value: text.tag.month },
        { value: text.tag.spending, numeric: true },
        ...(showIncome
          ? [
              { value: text.tag.income, numeric: true },
              { value: text.tag.net, numeric: true },
            ]
          : []),
      ]}
      rows={[...months].reverse().map((month) => [
        { value: formatMonth(month.month ?? "") },
        cell(month, "spending"),
        ...(showIncome
          ? [
              cell(month, "income"),
              {
                value: formatMoney(month.net ?? "0", currency, {
                  cents: true,
                  signed: true,
                }),
                numeric: true,
              },
            ]
          : []),
      ])}
    />
  );
}

/** Everything under the header, for a tag with at least one counted transaction. */
function TagReportBody({
  report,
  id,
  scope,
  stale,
}: {
  report: TagReport & { firstDate: string; today: string };
  id: string;
  scope: ReportScope;
  /** True while the other scope loads and these numbers are the last one's. */
  stale: boolean;
}) {
  const { firstDate, today } = report;
  const currency = report.currency ?? "USD";
  const months = report.monthlyTrend ?? [];
  const spending = report.spending ?? {};
  const showIncome = months.some((m) => !isZero(m.income));
  const categories = useCategories();
  const nameOf = nameIn(categoryNames(categories.data ?? []));
  // The same transactions the totals add up: this tag, from its first one to today.
  const params = useMemo(
    (): ReportParams => ({
      ...NO_FILTERS,
      period: { kind: "custom", from: firstDate, to: today },
      scope,
      tagIds: [id],
    }),
    [firstDate, today, scope, id],
  );
  const headingId = useId();
  // Narrowing belongs to the params it was clicked from; another scope ignores it.
  const [narrowed, setNarrowed] = useState<{
    drill: Drill;
    params: ReportParams;
  } | null>(null);
  const drill = narrowed?.params === params ? narrowed.drill : null;
  const onDrill = useCallback(
    (next: Drill) => {
      setNarrowed({ drill: next, params });
      goToSection(headingId);
    },
    [params, headingId],
  );
  const shared = { currency, params, onDrill };
  const totals = { currency, showIncome };

  return (
    <div
      aria-busy={stale}
      className={`flex flex-col gap-6 transition-opacity motion-reduce:transition-none print:gap-4 ${stale ? "opacity-60" : ""}`}
    >
      <dl
        className={`${card} grid gap-px overflow-hidden bg-line sm:grid-cols-3 print:grid-cols-3`}
      >
        <Total
          label={text.tag.thisMonth}
          totals={report.thisMonth}
          {...totals}
        />
        <Total label={text.tag.thisYear} totals={report.thisYear} {...totals} />
        <Total
          label={text.tag.since(formatDate(firstDate))}
          totals={report.sinceFirst}
          {...totals}
        />
      </dl>
      <ViewCard
        heading="h2"
        title={text.tag.trend}
        views={[
          {
            value: "chart",
            label: text.section.chart,
            content: <Trend months={months} {...totals} />,
          },
          {
            value: "table",
            label: text.section.table,
            content: (
              <TrendTable
                months={months}
                showIncome={showIncome}
                today={today}
                {...shared}
              />
            ),
          },
        ]}
      />
      <ViewCard
        heading="h2"
        title={text.tag.byCategory}
        views={[
          {
            value: "bars",
            label: text.spending.bars,
            content: (
              <GroupBars
                compare={false}
                spending={spending}
                nameOf={nameOf}
                {...shared}
              />
            ),
          },
          {
            value: "table",
            label: text.section.table,
            content: (
              <GroupsTable
                compare={false}
                groups={spending.groups ?? []}
                nameOf={nameOf}
                {...shared}
              />
            ),
          },
        ]}
      />
      <ViewCard
        heading="h2"
        title={text.tag.byMerchant}
        views={[
          {
            value: "bars",
            label: text.spending.bars,
            content: <MerchantBars spending={spending} {...shared} />,
          },
          {
            value: "table",
            label: text.section.table,
            content: (
              <MerchantsTable
                amountLabel={text.tag.amount}
                spending={spending}
                {...shared}
              />
            ),
          },
        ]}
      />
      <TransactionsArea
        headingId={headingId}
        heading={text.tag.transactions}
        params={params}
        flow="income_spending"
        drill={drill}
        onClearDrill={() => {
          setNarrowed(null);
          document.getElementById(headingId)?.focus({ preventScroll: true });
        }}
        currency={currency}
        enabled={!stale}
      />
    </div>
  );
}

/**
 * One tag's page (`/reports/tags/:id`): what it cost this month, this year, and since its first
 * transaction, month by month, by category and merchant, and the transactions themselves. Transfers
 * and pending transactions with the tag never count.
 */
export function TagReportPage() {
  const { id = "" } = useParams();
  const [search, setSearch] = useSearchParams();
  const canEdit = useCanEdit();
  const roleKnown = useMe().data?.role !== undefined;
  // The same rules as Reports: guests see the household only, and a household of one is always
  // Just me. Until that's known the page waits rather than ask for a scope it may have to drop.
  const alone = useIsOnePerson();
  const scope: ReportScope = !canEdit
    ? "household"
    : alone
      ? "me"
      : (scopeOf(search.get("scope")) ?? rememberedScope());
  const report = useTagReport(
    id,
    scope,
    roleKnown && !(canEdit && alone === null),
  );
  const showScopeSwitch = canEdit && alone === false;
  const setScope = (next: ReportScope) => {
    rememberScope(next);
    setSearch(
      (now) => {
        const params = new URLSearchParams(now);
        params.set("scope", next);
        return params;
      },
      { replace: true, preventScrollReset: true },
    );
  };
  const data = report.data;
  const name = data?.tag?.name ?? "";
  const missing =
    report.error instanceof ApiError && report.error.status === 404;

  return (
    <div className="flex flex-col gap-6 print:gap-4">
      <Link
        to="/reports"
        className="inline-flex items-center gap-2 self-start rounded-lg text-[15px] font-medium focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent print:hidden"
      >
        <ChevronLeft className="size-4" aria-hidden />
        {text.tag.back}
      </Link>
      {report.isError ? (
        <p role="alert" className="text-[15px] text-ink/70">
          {missing
            ? text.tag.missing
            : `${text.tag.loadFailed} ${messageFor(report.error)}`}
        </p>
      ) : !data ? (
        <p className="text-sm text-ink/70">{text.tag.loading}</p>
      ) : (
        <>
          <header className="flex flex-wrap items-center justify-between gap-x-6 gap-y-3">
            <div className="min-w-0">
              <div className="flex items-center gap-3 [&>span]:size-3.5">
                <TagDot color={data.tag?.color} />
                <PageTitle>{name}</PageTitle>
              </div>
              {data.firstDate && data.today && (
                <PageSubtitle>
                  {text.page.covers(
                    formatDate(data.firstDate),
                    formatDate(data.today),
                  )}
                </PageSubtitle>
              )}
              {scope === "me" && (
                <p className="hidden text-sm print:block">
                  {text.print.justMe}
                </p>
              )}
            </div>
            <div className="flex flex-wrap items-center gap-2 print:hidden">
              {showScopeSwitch && (
                <SegmentedControl<ReportScope>
                  legend={text.scope.legend}
                  options={[
                    { value: "household", label: text.scope.household },
                    { value: "me", label: text.scope.me },
                  ]}
                  value={scope}
                  onChange={setScope}
                />
              )}
              <Link
                to={`/reports?${new URLSearchParams({ tagId: id })}`}
                className={toolbarButton}
              >
                {text.tag.openInReports}
              </Link>
              <a
                href={tagReportCsvUrl(id, scope)}
                download
                aria-label={text.tag.exportLabel(name)}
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
          {data.firstDate && data.today ? (
            <TagReportBody
              report={{
                ...data,
                firstDate: data.firstDate,
                today: data.today,
              }}
              id={id}
              scope={scope}
              stale={report.isPlaceholderData}
            />
          ) : (
            <p className={`${card} px-5 py-4 text-[15px] text-ink/70`}>
              {scope === "me" && alone === false
                ? text.tag.emptyMine
                : text.tag.empty}
            </p>
          )}
        </>
      )}
    </div>
  );
}
