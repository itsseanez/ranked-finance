import {
  Bar,
  BarChart,
  CartesianGrid,
  Cell,
  Pie,
  PieChart,
  ReferenceLine,
  ResponsiveContainer,
  Tooltip,
  XAxis,
  YAxis,
} from "recharts";
import { useState, type ReactNode } from "react";
import { categoryLook } from "@/components/category-icons";
import { IconTile } from "@/components/IconTile";
import { SegmentedControl } from "@/components/SegmentedControl";
import { INK, LINE, tick, tooltipStyle } from "@/features/reports/chart-style";
import { DataTable, drillButton } from "@/features/reports/DataTable";
import { DonutCentre } from "@/features/reports/DonutCentre";
import { IncomePeers } from "@/features/reports/IncomePeers";
import { SectionCard } from "@/features/reports/SectionCard";
import {
  SwatchTooltip,
  type SwatchRow,
} from "@/features/reports/SwatchTooltip";
import { dateTicks } from "@/features/reports/date-ticks";
import {
  incomeBucketDrill,
  incomeDrill,
  incomePayerDrill,
  type OnDrill,
  type SectionProps,
} from "@/features/reports/drill";
import {
  incomeBarModel,
  incomeDonut,
  incomeLines,
  incomeTableRows,
  type IncomeBarRow,
  type IncomeBucket,
  type IncomeLine,
  type IncomeSeries,
} from "@/features/reports/income-chart";
import { formatYear } from "@/features/reports/period";
import { text } from "@/features/reports/text";
import { byStackedPosition } from "@/features/reports/tooltip-order";
import {
  hasFilters,
  parseIncomeBy,
  useIncomeBy,
  useIncomeView,
  type IncomeBy,
  type IncomeView,
  type ReportParams,
} from "@/features/reports/url-state";
import {
  formatMoney,
  formatMoneyCompact,
  formatShortDate,
  formatShortMonth,
} from "@/lib/money";

const t = text.income;

/** What every view of the section needs. */
type ViewProps = {
  lines: IncomeLine[];
  by: IncomeBy;
  currency: string;
  params: ReportParams;
  /** A line's name: the category's, the payer's, or No payer. */
  nameOf: (line: IncomeLine) => string;
  /** Narrows the transactions to one line over the whole period. */
  drillLine: (line: IncomeLine) => void;
};

/** A line's name as a button that narrows the transactions to it. */
function LineButton({
  name,
  onClick,
  className = "",
}: {
  name: string;
  onClick: () => void;
  className?: string;
}) {
  return (
    <button
      type="button"
      className={`${drillButton} min-w-0 truncate text-left ${className}`}
      aria-label={t.drill(name)}
      onClick={onClick}
    >
      {name}
    </button>
  );
}

/** Other's name, with the names it adds up on hover and for screen readers. */
function OtherName({ names }: { names: string }) {
  return (
    <span className="min-w-0 truncate" title={t.otherNames(names)}>
      {t.other}
      <span className="sr-only">{` (${names})`}</span>
    </span>
  );
}

/** A dashed, empty swatch: a line whose reversals beat what came in has no slice to match. */
const reversedSwatch =
  "size-3 shrink-0 rounded border border-dashed border-ink/50";

/**
 * Income per day, week, month, or year as stacked bars, one color per category or payer, with a
 * reversal below zero. The key above is a list of buttons, so keyboards and screen readers can
 * narrow the transactions to any line; a bar segment narrows to that line in that bucket.
 */
function IncomeBars({
  lines,
  buckets,
  unit,
  by,
  currency,
  params,
  reportTo,
  nameOf,
  drillLine,
  onDrill,
}: ViewProps & {
  buckets: IncomeBucket[];
  unit: string;
  reportTo: string | undefined;
  onDrill: OnDrill;
}) {
  const { series, rows, hasNegative } = incomeBarModel(
    lines,
    buckets,
    unit,
    currency,
  );
  const seriesName = (s: IncomeSeries) => (s.line ? nameOf(s.line) : t.other);
  const restNames = (s: IncomeSeries) => (s.rest ?? []).map(nameOf).join(", ");
  const byKey = new Map(series.map((s) => [s.dataKey, s]));
  const order = byStackedPosition(
    series.map((s) => s.dataKey),
    "",
  );
  const dayTicks =
    unit === "day" ? dateTicks(rows.map((row) => row.start)).ticks : undefined;
  const tickLabel = (start: string) => {
    if (!start) return "";
    if (unit === "day" || unit === "week") return formatShortDate(start);
    return unit === "year"
      ? formatYear(start.slice(0, 4))
      : formatShortMonth(start.slice(0, 7));
  };

  const drillSegment = (row: IncomeBarRow | undefined, s: IncomeSeries) => {
    if (!row?.counted || !row.shown[s.dataKey]) return;
    const name = seriesName(s);
    onDrill(
      incomeBucketDrill(
        params,
        { start: row.start, end: row.end },
        reportTo ?? row.end,
        s.key == null
          ? { kind: "all" }
          : by === "category"
            ? { kind: "category", key: s.key }
            : { kind: "payer", merchantKey: s.key || null },
        {
          title: text.drill.inPeriod(s.key == null ? t.title : name, row.label),
          total: s.key == null ? row.totalShown : row.shown[s.dataKey],
        },
      ),
    );
  };

  return (
    <div className="flex flex-col gap-3">
      <ul
        aria-label={t.legendLabel(by)}
        className="flex flex-wrap gap-x-5 gap-y-1.5 text-sm text-ink/70"
      >
        {series.map((s) => (
          <li key={s.dataKey} className="flex min-w-0 items-center gap-2">
            <span
              aria-hidden
              className="size-3 shrink-0 rounded"
              style={{ background: s.color }}
            />
            {s.line ? (
              <LineButton
                name={seriesName(s)}
                onClick={() => s.line && drillLine(s.line)}
              />
            ) : (
              <OtherName names={restNames(s)} />
            )}
            {s.negative && (
              <span className="shrink-0 text-xs text-ink/70">
                ({t.reversed})
              </span>
            )}
          </li>
        ))}
      </ul>
      <figure
        aria-label={t.chartLabel(
          text.incomeSpending.unit[unit]?.toLowerCase() ?? unit,
          by,
        )}
        className="h-72"
      >
        <ResponsiveContainer width="100%" height="100%">
          <BarChart
            data={rows}
            stackOffset="sign"
            margin={{ top: 8, right: 4, bottom: 0, left: 0 }}
          >
            <CartesianGrid vertical={false} stroke={LINE} />
            <XAxis
              dataKey="start"
              tickFormatter={tickLabel}
              tick={tick}
              stroke={LINE}
              minTickGap={16}
              ticks={dayTicks}
              interval={dayTicks ? 0 : "equidistantPreserveStart"}
            />
            <YAxis
              tickFormatter={(v: number) => formatMoneyCompact(v, currency)}
              tick={tick}
              stroke={LINE}
              width={64}
            />
            {hasNegative && (
              <ReferenceLine y={0} stroke={INK} strokeOpacity={0.4} />
            )}
            <Tooltip
              cursor={tooltipStyle.cursor}
              content={({ active, payload }) => {
                const row = payload?.[0]?.payload as IncomeBarRow | undefined;
                if (!active || !row?.counted) return null;
                const items: SwatchRow[] = [...(payload ?? [])]
                  .filter((entry) => row.shown[String(entry.dataKey)])
                  .sort((a, b) => order(a) - order(b))
                  .flatMap((entry) => {
                    const s = byKey.get(String(entry.dataKey));
                    return s
                      ? [
                          {
                            key: s.dataKey,
                            name: seriesName(s),
                            amount: row.shown[s.dataKey],
                            color: s.color,
                          },
                        ]
                      : [];
                  });
                items.push({
                  key: "total",
                  name: t.netTotal,
                  amount: row.totalShown,
                  color: INK,
                  line: true,
                });
                return <SwatchTooltip title={row.label} rows={items} />;
              }}
            />
            {series.map((s) => (
              <Bar
                key={s.dataKey}
                dataKey={s.dataKey}
                name={s.dataKey}
                stackId="income"
                fill={s.color}
                stroke={s.negative ? INK : undefined}
                strokeDasharray={s.negative ? "3 2" : undefined}
                isAnimationActive={false}
                className="cursor-pointer"
                onClick={(_, index) => drillSegment(rows[index], s)}
              />
            ))}
          </BarChart>
        </ResponsiveContainer>
      </figure>
      {hasNegative && <p className="text-sm text-ink/70">{t.belowZero}</p>}
    </div>
  );
}

/**
 * Each category's or payer's share of income: the six largest as slices, the rest as Other, net
 * income in the centre. The list beside the donut names every slice, and every line whose
 * reversals beat what came in, with its amount, and is what keyboards and screen readers use.
 */
function IncomeDonut({
  lines,
  by,
  currency,
  total,
  nameOf,
  drillLine,
}: ViewProps & { total: string | undefined }) {
  const [hovered, setHovered] = useState<number | null>(null);
  const { slices, negatives, zeroes, netTotal } = incomeDonut(lines, total);
  const money = (v: string) => formatMoney(v, currency);
  const data = slices.map((s) => ({
    ...s,
    id: s.key ?? "\u0000other",
    name: s.line ? nameOf(s.line) : t.other,
    shownAmount: money(s.amount),
  }));
  const picture = (key: string | null) =>
    by === "category" && key != null ? (
      <IconTile picture={categoryLook(key).picture} size="sm" />
    ) : null;
  const amountCell = (amount: string, share: string) => (
    <span className="ml-auto shrink-0 whitespace-nowrap tabular-nums">
      {amount}
      <span className="ml-2 inline-block w-9 text-right text-ink/70">
        {share}
      </span>
    </span>
  );
  return (
    <div className="flex flex-col gap-3">
      <div className="flex flex-col items-center gap-6 sm:flex-row sm:items-center">
        {data.length > 0 ? (
          <figure
            aria-label={t.donutLabel(by)}
            className="relative size-56 shrink-0"
          >
            <ResponsiveContainer width="100%" height="100%">
              <PieChart>
                <Pie
                  data={data}
                  dataKey="cents"
                  nameKey="name"
                  innerRadius="62%"
                  outerRadius="100%"
                  paddingAngle={1}
                  stroke="var(--color-card)"
                  strokeWidth={2}
                  isAnimationActive={false}
                  rootTabIndex={-1}
                  onClick={(_, index) => {
                    const line = data[index]?.line;
                    if (line) drillLine(line);
                  }}
                  onMouseEnter={(_, index) => setHovered(index)}
                  onMouseLeave={() => setHovered(null)}
                >
                  {data.map((d) => (
                    <Cell
                      key={d.id}
                      fill={d.color}
                      className={d.line ? "cursor-pointer" : undefined}
                    />
                  ))}
                </Pie>
              </PieChart>
            </ResponsiveContainer>
            {hovered != null && data[hovered] ? (
              <DonutCentre
                size="lg"
                label={data[hovered].name}
                amount={data[hovered].shownAmount}
                share={text.spending.share(data[hovered].share)}
              />
            ) : (
              <DonutCentre
                size="lg"
                label={t.netTotal}
                amount={money(netTotal)}
              />
            )}
          </figure>
        ) : (
          <p className="text-sm text-ink/70">
            {negatives.length > 0 ? t.allReversed : t.allZero}
          </p>
        )}
        <ul
          aria-label={t.donutList(by)}
          className="flex w-full min-w-0 flex-col gap-2 text-sm"
        >
          {data.map((d) => (
            <li key={d.id} className="flex items-center gap-2.5">
              <span
                aria-hidden
                className="size-3 shrink-0 rounded"
                style={{ background: d.color }}
              />
              {picture(d.key)}
              {d.line ? (
                <LineButton
                  name={d.name}
                  onClick={() => d.line && drillLine(d.line)}
                />
              ) : (
                <OtherName names={(d.rest ?? []).map(nameOf).join(", ")} />
              )}
              {amountCell(d.shownAmount, text.spending.share(d.share))}
            </li>
          ))}
          {zeroes.map((line) => (
            <li key={`zero-${line.key}`} className="flex items-center gap-2.5">
              <span aria-hidden className={reversedSwatch} />
              {picture(line.key)}
              <LineButton name={nameOf(line)} onClick={() => drillLine(line)} />
              {amountCell(money(line.amount), t.noShare)}
            </li>
          ))}
          {negatives.map((line) => (
            <li
              key={`reversed-${line.key}`}
              className="flex items-center gap-2.5"
            >
              <span aria-hidden className={reversedSwatch} />
              {picture(line.key)}
              <LineButton name={nameOf(line)} onClick={() => drillLine(line)} />
              <span className="shrink-0 text-xs text-ink/70">
                ({t.reversed})
              </span>
              {amountCell(money(line.amount), t.noShare)}
            </li>
          ))}
          <li className="flex items-center gap-2.5 border-t border-line pt-2 font-medium">
            <span aria-hidden className="size-3 shrink-0" />
            <span className="min-w-0 truncate">{t.netTotal}</span>
            {amountCell(money(netTotal), "")}
          </li>
        </ul>
      </div>
      {negatives.length > 0 && data.length > 0 && (
        <p className="text-sm text-ink/70">
          {t.reversedNote(negatives.length, by)}
        </p>
      )}
    </div>
  );
}

/** Every category or payer, none folded into Other, with a net income row at the end. */
function IncomeTable({
  lines,
  by,
  currency,
  total,
  nameOf,
  drillLine,
}: ViewProps & { total: string | undefined }) {
  const { rows, netTotal } = incomeTableRows(lines, total);
  const money = (v: string) => formatMoney(v, currency);
  const share = (s: number | null) =>
    s == null ? t.noShare : text.spending.share(s);
  const payers = by === "payer";
  return (
    <DataTable
      caption={t.tableCaption(by)}
      head={[
        { value: payers ? t.payer : t.category },
        ...(payers ? [{ value: t.count, numeric: true }] : []),
        { value: t.amount, numeric: true },
        { value: t.share, numeric: true },
      ]}
      rows={[
        ...rows.map((row) => [
          {
            value: (
              <span className="flex items-center gap-2.5">
                {!payers && (
                  <IconTile picture={categoryLook(row.key).picture} size="sm" />
                )}
                <LineButton
                  name={nameOf(row.line)}
                  onClick={() => drillLine(row.line)}
                />
              </span>
            ),
          },
          ...(payers ? [{ value: row.line.count ?? 0, numeric: true }] : []),
          { value: money(row.amount), numeric: true },
          { value: share(row.share), numeric: true },
        ]),
        [
          { value: <span className="font-semibold">{t.netTotal}</span> },
          ...(payers ? [{ value: "", numeric: true }] : []),
          {
            value: <span className="font-semibold">{money(netTotal)}</span>,
            numeric: true,
          },
          { value: "", numeric: true },
        ],
      ]}
    />
  );
}

/**
 * The Income tab: where the money came from, by category or by payer, as stacked bars over the
 * period (the same buckets as Income and spending), a donut, or a table, with how the household's
 * income after tax compares. Every category and payer, No payer included, narrows the transactions
 * below.
 */
export function IncomeSection({
  report,
  params,
  nameOf,
  onDrill,
  frame,
  peerContext,
}: SectionProps) {
  // Inside the Reports page the view and split are controlled (the URL's wins, then the saved
  // report's or your layout's); on its own the section reads and writes the URL.
  const [urlView, setUrlView] = useIncomeView();
  const [urlBy, setUrlBy] = useIncomeBy();
  const view = frame?.view ?? urlView;
  const by = parseIncomeBy(
    new URLSearchParams({ incomeBy: frame?.cardViews?.by ?? urlBy }),
  );
  const setView = (next: string) =>
    frame?.onViewChange
      ? frame.onViewChange(next)
      : setUrlView(next as IncomeView);
  const setBy = (next: IncomeBy) =>
    frame?.onCardViewChange
      ? frame.onCardViewChange("by", next)
      : setUrlBy(next);

  const currency = report.currency ?? "USD";
  const income = report.income ?? {};
  const unit = income.unit ?? report.incomeSpending?.unit ?? "month";
  const { lines, buckets } = incomeLines(income, by);
  const money = (v: string) => formatMoney(v, currency);
  const lineName = (line: IncomeLine) =>
    by === "category"
      ? nameOf(line.key)
      : line.key === ""
        ? t.noPayer
        : line.merchant || line.key;
  const drillLine = (line: IncomeLine) => {
    const shown = { title: lineName(line), total: money(line.amount) };
    onDrill(
      by === "category"
        ? incomeDrill(params, line.key, shown)
        : incomePayerDrill(params, line.key, shown),
    );
  };
  const shared: ViewProps = {
    lines,
    by,
    currency,
    params,
    nameOf: lineName,
    drillLine,
  };
  const empty = lines.length === 0;
  const emptyMessage = (
    <p className="text-[15px]">
      {hasFilters(params) ? t.noIncome : t.noIncomeUnfiltered}
    </p>
  );
  const content = (shown: ReactNode) => (empty ? emptyMessage : shown);

  return (
    <SectionCard
      title={t.title}
      subtitle={
        view === "bars"
          ? text.incomeSpending.by[unit]
          : by === "category"
            ? t.byCategory
            : t.byPayer
      }
      csvSection="income"
      view={view}
      onViewChange={setView}
      extraControls={
        <SegmentedControl<IncomeBy>
          legend={t.byLegend}
          value={by}
          onChange={setBy}
          options={[
            { value: "category", label: t.byCategory },
            { value: "payer", label: t.byPayer },
          ]}
        />
      }
      views={[
        {
          value: "bars",
          label: t.bars,
          content: content(
            <IncomeBars
              {...shared}
              buckets={buckets}
              unit={unit}
              reportTo={report.to}
              onDrill={onDrill}
            />,
          ),
        },
        {
          value: "donut",
          label: t.donut,
          content: content(<IncomeDonut {...shared} total={income.total} />),
        },
        {
          value: "table",
          label: text.section.table,
          content: content(<IncomeTable {...shared} total={income.total} />),
        },
      ]}
      peer={
        <IncomePeers
          params={params}
          context={peerContext}
          currency={currency}
        />
      }
    />
  );
}
