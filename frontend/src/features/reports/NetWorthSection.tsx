import {
  Area,
  CartesianGrid,
  ComposedChart,
  Line,
  ReferenceLine,
  ResponsiveContainer,
  Tooltip,
  XAxis,
  YAxis,
} from "recharts";
import { netWorthCardText } from "@/components/net-worth-card-text";
import { ChartLegend } from "@/features/reports/ChartLegend";
import {
  ACCENT,
  DEBT,
  GAIN,
  INK,
  LINE,
  MUTED,
  WARN,
  tick,
  tooltipStyle,
} from "@/features/reports/chart-style";
import { DataTable } from "@/features/reports/DataTable";
import { dateTicks } from "@/features/reports/date-ticks";
import { printRows } from "@/features/reports/print-rows";
import { NetWorthPeers } from "@/features/reports/NetWorthPeers";
import { SectionCard } from "@/features/reports/SectionCard";
import { SwatchTooltip } from "@/features/reports/SwatchTooltip";
import type { SectionProps } from "@/features/reports/drill";
import type { SectionView } from "@/features/reports/SectionCard";
import { text } from "@/features/reports/text";
import { byStackedPosition } from "@/features/reports/tooltip-order";
import { hasFilters } from "@/features/reports/url-state";
import {
  formatDate,
  formatMoney,
  formatMoneyCompact,
  formatShortDate,
  formatShortMonth,
} from "@/lib/money";
import { accountGroupKeys, liabilityGroupKeys } from "@/lib/net-worth-filter";

/**
 * The accounts panel's groups, in its order and with its names. Credit cards and loans are
 * negative; the chart stacks by sign, so they sit below zero.
 */
const GROUPS = accountGroupKeys;
const TOTAL = "total";
const groupName = (key: string) =>
  key === TOTAL
    ? text.netWorth.title
    : (netWorthCardText.typeGroups[key] ?? key);
const COLORS: Record<string, string> = {
  cash: GAIN,
  investments: ACCENT,
  credit_cards: DEBT,
  loans: MUTED,
  property: WARN,
};

/** How one group moved over the range. Debts read as debt paid down or new debt. */
function changeText(group: string, change: string, currency: string): string {
  const value = Number(change);
  if (liabilityGroupKeys.includes(group)) {
    // The group is negative, so a rise means debt fell.
    const amount = formatMoney(change.replace(/^-/, ""), currency);
    if (value > 0) return text.netWorth.debtPaidDown(amount);
    if (value < 0) return text.netWorth.newDebt(amount);
    return text.netWorth.noDebtChange;
  }
  return formatMoney(change, currency, { signed: true });
}

/**
 * Net worth over the range: the net worth line (Chart), or the types stacked with the line on top
 * (By type), each type's change below, and a table. Filters never apply.
 */
export function NetWorthSection({
  report,
  params,
  frame,
  peerContext,
}: SectionProps) {
  const currency = report.currency ?? "USD";
  const money = (v: string | undefined) => formatMoney(v ?? "0", currency);
  const nw = report.netWorth ?? {};
  const points = nw.points ?? [];
  const present = GROUPS.filter(
    (g) => nw.change?.[g] != null || points.some((p) => p.byGroup?.[g] != null),
  );
  const axis = dateTicks(points.map((p) => p.date ?? ""));
  const data = points.map((p) => ({
    date: p.date ?? "",
    shown: Object.fromEntries(
      present.map((g) => [g, money(p.byGroup?.[g])]),
    ) as Record<string, string>,
    total: money(p.total),
    // For drawing only; every amount shown is the server's string.
    ...Object.fromEntries(present.map((g) => [g, Number(p.byGroup?.[g] ?? 0)])),
    value: Number(p.total ?? 0),
  }));

  /** The line alone (Chart), or the stacked types under it (By type). */
  const chartContent = (byType: boolean) =>
    data.length === 0 ? (
      <p className="text-sm text-ink/70">{text.section.empty}</p>
    ) : (
      <div className="flex flex-col gap-4">
        <ChartLegend
          items={[
            ...(byType
              ? present.map((g) => ({
                  label: groupName(g),
                  color: COLORS[g],
                }))
              : []),
            {
              label: text.netWorth.title,
              color: byType ? INK : ACCENT,
              line: true,
            },
          ]}
        />
        <figure
          aria-label={
            byType ? text.netWorth.chartLabel : text.netWorth.lineChartLabel
          }
          className="h-72"
        >
          <ResponsiveContainer width="100%" height="100%">
            <ComposedChart
              data={data}
              stackOffset="sign"
              margin={{ top: 8, right: 8, bottom: 0, left: 0 }}
            >
              <CartesianGrid vertical={false} stroke={LINE} />
              <XAxis
                dataKey="date"
                ticks={axis.ticks}
                interval={0}
                tickFormatter={(d: string) =>
                  !d
                    ? ""
                    : axis.unit === "month"
                      ? formatShortMonth(d.slice(0, 7))
                      : formatShortDate(d)
                }
                tick={tick}
                stroke={LINE}
              />
              <YAxis
                tickFormatter={(v: number) => formatMoneyCompact(v, currency)}
                tick={tick}
                stroke={LINE}
                width={64}
              />
              <ReferenceLine y={0} stroke={INK} strokeOpacity={0.4} />
              <Tooltip
                cursor={tooltipStyle.cursor}
                content={({ active, label, payload }) => {
                  if (!active || !payload?.length) return null;
                  const order = byStackedPosition(present, "value");
                  const rows = [...payload]
                    .sort((a, b) => order(a) - order(b))
                    .map((entry) => {
                      const key = String(entry.name);
                      const row = entry.payload as {
                        shown: Record<string, string>;
                        total: string;
                      };
                      const total = key === TOTAL;
                      return {
                        key,
                        name: groupName(key),
                        amount: total ? row.total : row.shown[key],
                        color: total ? (byType ? INK : ACCENT) : COLORS[key],
                        line: total && byType,
                      };
                    });
                  return (
                    <SwatchTooltip
                      title={formatDate(String(label))}
                      rows={rows}
                    />
                  );
                }}
              />
              {byType ? (
                present.map((g) => (
                  <Area
                    key={g}
                    dataKey={g}
                    name={g}
                    stackId="worth"
                    type="linear"
                    stroke={COLORS[g]}
                    fill={COLORS[g]}
                    fillOpacity={0.25}
                    strokeWidth={1.5}
                    isAnimationActive={false}
                  />
                ))
              ) : (
                <Area
                  dataKey="value"
                  name={TOTAL}
                  type="linear"
                  stroke={ACCENT}
                  fill={ACCENT}
                  fillOpacity={0.12}
                  strokeWidth={2}
                  isAnimationActive={false}
                />
              )}
              {byType && (
                <Line
                  dataKey="value"
                  name={TOTAL}
                  type="linear"
                  stroke={INK}
                  strokeWidth={2.5}
                  dot={false}
                  isAnimationActive={false}
                />
              )}
            </ComposedChart>
          </ResponsiveContainer>
        </figure>
        <div>
          <h3 className="text-sm font-medium text-ink/70">
            {text.netWorth.change}
          </h3>
          <dl className="mt-2 grid grid-cols-2 gap-x-6 gap-y-3 sm:grid-cols-3 xl:grid-cols-5">
            {present.map((g) => (
              <div key={g} className="min-w-0">
                <dt className="flex items-center gap-2 text-sm text-ink/70">
                  <span
                    aria-hidden
                    className="size-2.5 rounded-sm"
                    style={{ background: COLORS[g] }}
                  />
                  {groupName(g)}
                </dt>
                <dd className="mt-0.5 text-[15px] font-semibold tabular-nums">
                  {changeText(g, nw.change?.[g] ?? "0", currency)}
                </dd>
              </div>
            ))}
          </dl>
        </div>
      </div>
    );

  const tableOf = (rows: typeof points) => (
    <DataTable
      caption={text.netWorth.title}
      head={[
        { value: text.netWorth.date },
        ...present.map((g) => ({
          value: groupName(g),
          numeric: true,
        })),
        { value: text.netWorth.total, numeric: true },
      ]}
      rows={rows.map((p) => [
        { value: p.date ? formatDate(p.date) : "" },
        ...present.map((g) => ({
          value: money(p.byGroup?.[g]),
          numeric: true,
        })),
        { value: money(p.total), numeric: true },
      ])}
    />
  );
  const tableContent = tableOf(points);

  const views: SectionView[] = [
    { value: "chart", label: text.section.chart, content: chartContent(false) },
    {
      value: "by_type",
      label: text.section.byType,
      content: chartContent(true),
    },
    { value: "table", label: text.section.table, content: tableContent },
  ];

  return (
    <SectionCard
      title={text.netWorth.title}
      csvSection="net-worth"
      {...frame}
      note={
        hasFilters(params)
          ? text.page.netWorthIgnoresFilters[params.scope]
          : undefined
      }
      views={views}
      printTable={points.length > 0 ? tableOf(printRows(points)) : undefined}
      peer={
        <NetWorthPeers
          params={params}
          context={peerContext}
          currency={currency}
        />
      }
    />
  );
}
