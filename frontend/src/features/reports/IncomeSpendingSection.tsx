import {
  Bar,
  CartesianGrid,
  ComposedChart,
  LabelList,
  Line,
  ReferenceLine,
  ResponsiveContainer,
  Tooltip,
  XAxis,
  YAxis,
} from "recharts";
import { ChartLegend } from "@/features/reports/ChartLegend";
import {
  ACCENT,
  CARD,
  GAIN,
  INK,
  LINE,
  tick,
  tooltipStyle,
} from "@/features/reports/chart-style";
import { DataTable, drillButton } from "@/features/reports/DataTable";
import { IncomePeers } from "@/features/reports/IncomePeers";
import { SectionCard } from "@/features/reports/SectionCard";
import { dateTicks } from "@/features/reports/date-ticks";
import { bucketFlowDrill, type SectionProps } from "@/features/reports/drill";
import {
  incomeSpendingRows,
  isRunning,
  savedSoFarNeedsDot,
  type Bucket,
  type Row,
} from "@/features/reports/income-spending-rows";
import { text } from "@/features/reports/text";
import { byPlottedValue } from "@/features/reports/tooltip-order";
import { formatYear } from "@/features/reports/period";
import { hasFilters } from "@/features/reports/url-state";
import {
  formatMoneyCompact,
  formatShortDate,
  formatShortMonth,
} from "@/lib/money";

/** Beyond this many buckets the rate labels crowd each other; the tooltip and table still have them. */
const MAX_LABELED = 24;
/** Spending's bar: the ink, faded, so it reads as neutral beside income's green. */
const SPENDING_OPACITY = 0.35;

/** A rate label above its point, or "—" for a bucket without income. */
function rateLabel(dash: boolean) {
  return function Label(props: {
    x?: number | string;
    y?: number | string;
    value?: unknown;
  }) {
    if (props.value == null || props.x == null || props.y == null) return null;
    return (
      <text
        x={Number(props.x)}
        y={Number(props.y) - 10}
        textAnchor="middle"
        fontSize={11}
        fontWeight={600}
        fill={INK}
        fillOpacity={dash ? 0.7 : 1}
        // An outline in the card's color, so the number reads on top of a bar.
        stroke={CARD}
        strokeWidth={4}
        strokeLinejoin="round"
        paintOrder="stroke"
      >
        {dash ? text.incomeSpending.noRate : text.percent(Number(props.value))}
      </text>
    );
  };
}

/**
 * Income and spending as a bar pair per day, week, month, or year (the server picks which suits the
 * period). By day and week a line adds up what's saved so far; by month and year it is each one's
 * savings rate, on its own axis.
 */
export function IncomeSpendingSection({
  report,
  params,
  onDrill,
  frame,
  peerContext,
}: SectionProps) {
  const currency = report.currency ?? "USD";
  const is = report.incomeSpending ?? {};
  const unit = is.unit ?? "month";
  const running = isRunning(unit);
  const buckets = is.buckets ?? [];
  const data = incomeSpendingRows(buckets, unit, currency);
  const labeled = data.length <= MAX_LABELED;
  const dayTicks =
    unit === "day" ? dateTicks(data.map((row) => row.start)).ticks : undefined;
  // Early in a month there is often no paycheck yet, so by day and week spending alone still draws.
  const showNoIncome =
    is.noIncome && !(running && data.some((row) => row.income || row.spending));

  const tickLabel = (start: string) => {
    if (!start) return "";
    if (running) return formatShortDate(start);
    return unit === "year"
      ? formatYear(start.slice(0, 4))
      : formatShortMonth(start.slice(0, 7));
  };

  const drillBucket = (
    row: Row,
    bucket: Bucket | undefined,
    flow: "income" | "spending",
  ) => {
    if (!bucket || row[flow] === null) return;
    const amount = row.shown[flow];
    const title = text.drill.inPeriod(text.incomeSpending[flow], row.label);
    onDrill(
      bucketFlowDrill(
        params,
        { start: row.start, end: bucket.end ?? row.start },
        report.to ?? row.start,
        flow,
        { title, total: amount },
      ),
    );
  };

  /** A bucket's income or spending, as a button that narrows the transactions behind it. */
  const flowCell = (row: Row, bucket: Bucket, flow: "income" | "spending") => {
    const amount = row.shown[flow];
    const title = text.drill.inPeriod(text.incomeSpending[flow], row.label);
    return (
      <button
        type="button"
        className={drillButton}
        aria-label={text.incomeSpending.drill(title)}
        onClick={() => drillBucket(row, bucket, flow)}
      >
        {amount}
      </button>
    );
  };

  return (
    <SectionCard
      title={text.incomeSpending.title}
      subtitle={text.incomeSpending.by[unit]}
      csvSection="income-spending"
      {...frame}
      peer={
        <IncomePeers
          params={params}
          context={peerContext}
          currency={currency}
        />
      }
      chart={
        showNoIncome ? (
          <p className="text-[15px]">
            {hasFilters(params)
              ? text.incomeSpending.noIncome
              : text.incomeSpending.noIncomeUnfiltered}
          </p>
        ) : data.length === 0 ? (
          <p className="text-sm text-ink/70">{text.section.empty}</p>
        ) : (
          <div className="flex flex-col gap-3">
            <ChartLegend
              items={[
                { label: text.incomeSpending.income, color: GAIN },
                {
                  label: text.incomeSpending.spending,
                  color: `color-mix(in srgb, ${INK} ${SPENDING_OPACITY * 100}%, transparent)`,
                },
                {
                  label: running
                    ? text.incomeSpending.savedSoFar
                    : text.incomeSpending.savingsRate,
                  color: ACCENT,
                  line: true,
                },
              ]}
            />
            <figure
              aria-label={text.incomeSpending.chartLabel[unit]}
              className="h-72"
            >
              <ResponsiveContainer width="100%" height="100%">
                <ComposedChart
                  data={data}
                  margin={{ top: 24, right: 4, bottom: 0, left: 0 }}
                  barGap={2}
                >
                  <CartesianGrid vertical={false} stroke={LINE} />
                  <XAxis
                    dataKey="start"
                    tickFormatter={tickLabel}
                    tick={tick}
                    stroke={LINE}
                    minTickGap={16}
                    ticks={dayTicks}
                    // Every bucket, or every second or third: never an uneven gap.
                    interval={dayTicks ? 0 : "equidistantPreserveStart"}
                  />
                  <YAxis
                    yAxisId="money"
                    tickFormatter={(v: number) =>
                      formatMoneyCompact(v, currency)
                    }
                    tick={tick}
                    stroke={LINE}
                    width={64}
                  />
                  {!running && (
                    <YAxis
                      yAxisId="rate"
                      orientation="right"
                      tickFormatter={(v: number) => text.percent(v)}
                      tick={tick}
                      stroke={LINE}
                      width={44}
                      domain={[
                        (min: number) => Math.min(0, Math.floor(min / 10) * 10),
                        (max: number) => Math.max(10, Math.ceil(max / 10) * 10),
                      ]}
                    />
                  )}
                  {running && (
                    <ReferenceLine
                      yAxisId="money"
                      y={0}
                      stroke={INK}
                      strokeOpacity={0.4}
                    />
                  )}
                  <Tooltip
                    {...tooltipStyle}
                    itemSorter={(entry) =>
                      // The rate has its own axis, so it goes last; the bars go by amount.
                      entry.dataKey === "rate"
                        ? Infinity
                        : byPlottedValue()(entry)
                    }
                    labelFormatter={(start, payload) =>
                      (payload[0]?.payload as Row | undefined)?.label ??
                      tickLabel(String(start))
                    }
                    formatter={(_value, name, item) => {
                      const shown = (item.payload as Row).shown;
                      if (name === "income")
                        return [shown.income, text.incomeSpending.income];
                      if (name === "spending")
                        return [shown.spending, text.incomeSpending.spending];
                      if (name === "savedSoFar")
                        return [
                          shown.savedSoFar,
                          text.incomeSpending.savedSoFar,
                        ];
                      if (name === "rate")
                        return [shown.rate, text.incomeSpending.savingsRate];
                      return null;
                    }}
                  />
                  <Bar
                    yAxisId="money"
                    dataKey="income"
                    name="income"
                    fill={GAIN}
                    radius={[3, 3, 0, 0]}
                    isAnimationActive={false}
                    className="cursor-pointer"
                    onClick={(_, index) =>
                      drillBucket(data[index], buckets[index], "income")
                    }
                  />
                  <Bar
                    yAxisId="money"
                    dataKey="spending"
                    name="spending"
                    fill={INK}
                    fillOpacity={SPENDING_OPACITY}
                    radius={[3, 3, 0, 0]}
                    isAnimationActive={false}
                    className="cursor-pointer"
                    onClick={(_, index) =>
                      drillBucket(data[index], buckets[index], "spending")
                    }
                  />
                  {running && (
                    <Line
                      yAxisId="money"
                      dataKey="savedSoFar"
                      name="savedSoFar"
                      stroke={ACCENT}
                      strokeWidth={2}
                      dot={
                        savedSoFarNeedsDot(data) && {
                          r: 3,
                          fill: ACCENT,
                          stroke: ACCENT,
                        }
                      }
                      connectNulls={false}
                      isAnimationActive={false}
                    />
                  )}
                  {!running && (
                    <Line
                      yAxisId="rate"
                      dataKey="rate"
                      name="rate"
                      stroke={ACCENT}
                      strokeWidth={2}
                      dot={{ r: 3, fill: ACCENT, stroke: ACCENT }}
                      connectNulls={false}
                      isAnimationActive={false}
                    >
                      {labeled && <LabelList content={rateLabel(false)} />}
                    </Line>
                  )}
                  {/* Invisible: it only places the "—" of a bucket without income. */}
                  {!running && (
                    <Line
                      yAxisId="rate"
                      dataKey="noRate"
                      name="noRate"
                      stroke="none"
                      dot={false}
                      activeDot={false}
                      legendType="none"
                      tooltipType="none"
                      isAnimationActive={false}
                    >
                      {labeled && <LabelList content={rateLabel(true)} />}
                    </Line>
                  )}
                </ComposedChart>
              </ResponsiveContainer>
            </figure>
          </div>
        )
      }
      table={
        <DataTable
          caption={text.incomeSpending.title}
          head={[
            { value: text.incomeSpending.unit[unit] },
            { value: text.incomeSpending.income, numeric: true },
            { value: text.incomeSpending.spending, numeric: true },
            { value: text.incomeSpending.saved, numeric: true },
            {
              value: running
                ? text.incomeSpending.savedSoFar
                : text.incomeSpending.savingsRate,
              numeric: true,
            },
          ]}
          rows={data.flatMap((row, i) =>
            // A day or week to come has nothing to list yet.
            row.income === null
              ? []
              : [
                  [
                    { value: row.label },
                    {
                      value: flowCell(row, buckets[i], "income"),
                      numeric: true,
                    },
                    {
                      value: flowCell(row, buckets[i], "spending"),
                      numeric: true,
                    },
                    { value: row.shown.saved, numeric: true },
                    {
                      value: running ? row.shown.savedSoFar : row.shown.rate,
                      numeric: true,
                    },
                  ],
                ],
          )}
        />
      }
    />
  );
}
