import {
  Bar,
  CartesianGrid,
  ComposedChart,
  LabelList,
  Line,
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
import { monthFlowDrill, type SectionProps } from "@/features/reports/drill";
import { text } from "@/features/reports/text";
import { byPlottedValue } from "@/features/reports/tooltip-order";
import { hasFilters } from "@/features/reports/url-state";
import {
  formatMoney,
  formatMoneyCompact,
  formatMonth,
  formatShortMonth,
} from "@/lib/money";

/** Beyond this many months the rate labels crowd each other; the tooltip and table still have them. */
const MAX_LABELED_MONTHS = 24;
/** Spending's bar: the ink, faded, so it reads as neutral beside income's green. */
const SPENDING_OPACITY = 0.35;

type Point = {
  month: string;
  income: number;
  spending: number;
  rate: number | null;
  /** 0 where the month has no rate, so its "—" sits on the 0% line; null elsewhere. */
  noRate: number | null;
  shown: { income: string; spending: string; rate: string };
};

/** A rate label above its point, or "—" for a month without income. */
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

/** Income and spending as a bar pair per month, with the savings rate as a line on its own axis. */
export function IncomeSpendingSection({
  report,
  params,
  onDrill,
  frame,
  peerContext,
}: SectionProps) {
  const currency = report.currency ?? "USD";
  const money = (v: string | undefined) => formatMoney(v ?? "0", currency);
  const is = report.incomeSpending ?? {};
  const months = is.months ?? [];
  const rate = (n: number | undefined | null) =>
    n == null ? text.incomeSpending.noRate : text.percent(n);
  const data: Point[] = months.map((m) => ({
    month: m.month ?? "",
    // For drawing only; every amount shown is the server's string.
    income: Number(m.income ?? 0),
    spending: Number(m.spending ?? 0),
    rate: m.savingsRate ?? null,
    noRate: m.savingsRate == null ? 0 : null,
    shown: {
      income: money(m.income),
      spending: money(m.spending),
      rate: rate(m.savingsRate),
    },
  }));
  const labeled = data.length <= MAX_LABELED_MONTHS;

  /** A month's income or spending, as a button that opens the transactions behind it. */
  const flowCell = (
    month: string | undefined,
    flow: "income" | "spending",
    amount: string | undefined,
  ) => {
    if (!month) return money(amount);
    const title = text.drill.inMonth(
      flow === "income"
        ? text.incomeSpending.income
        : text.incomeSpending.spending,
      formatMonth(month),
    );
    return (
      <button
        type="button"
        className={drillButton}
        aria-label={text.incomeSpending.drill(title)}
        onClick={() =>
          onDrill(
            monthFlowDrill(params, month, flow, {
              title,
              total: money(amount),
            }),
          )
        }
      >
        {money(amount)}
      </button>
    );
  };

  return (
    <SectionCard
      title={text.incomeSpending.title}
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
        is.noIncome ? (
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
                  label: text.incomeSpending.savingsRate,
                  color: ACCENT,
                  line: true,
                },
              ]}
            />
            <figure
              aria-label={text.incomeSpending.chartLabel}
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
                    dataKey="month"
                    tickFormatter={(m: string) =>
                      m ? formatShortMonth(m) : ""
                    }
                    tick={tick}
                    stroke={LINE}
                    minTickGap={16}
                    // Every month, or every second or third: never an uneven gap.
                    interval="equidistantPreserveStart"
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
                  <Tooltip
                    {...tooltipStyle}
                    itemSorter={(entry) =>
                      // The rate has its own axis, so it goes last; the bars go by amount.
                      entry.dataKey === "rate"
                        ? Infinity
                        : byPlottedValue()(entry)
                    }
                    labelFormatter={(m) => formatMonth(String(m))}
                    formatter={(_value, name, item) => {
                      const shown = (item.payload as Point).shown;
                      if (name === "income")
                        return [shown.income, text.incomeSpending.income];
                      if (name === "spending")
                        return [shown.spending, text.incomeSpending.spending];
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
                  />
                  <Bar
                    yAxisId="money"
                    dataKey="spending"
                    name="spending"
                    fill={INK}
                    fillOpacity={SPENDING_OPACITY}
                    radius={[3, 3, 0, 0]}
                    isAnimationActive={false}
                  />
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
                  {/* Invisible: it only places the "—" of a month without income. */}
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
            { value: text.incomeSpending.month },
            { value: text.incomeSpending.income, numeric: true },
            { value: text.incomeSpending.spending, numeric: true },
            { value: text.incomeSpending.saved, numeric: true },
            { value: text.incomeSpending.savingsRate, numeric: true },
          ]}
          rows={months.map((m) => [
            { value: m.month ? formatMonth(m.month) : "" },
            { value: flowCell(m.month, "income", m.income), numeric: true },
            {
              value: flowCell(m.month, "spending", m.spending),
              numeric: true,
            },
            { value: money(m.saved), numeric: true },
            { value: rate(m.savingsRate), numeric: true },
          ])}
        />
      }
    />
  );
}
