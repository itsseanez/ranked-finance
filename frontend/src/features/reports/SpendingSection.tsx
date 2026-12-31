import { ChevronRight, Download } from "lucide-react";
import { Fragment, useId, useState, type ReactNode } from "react";
import {
  CartesianGrid,
  Cell,
  Line,
  LineChart,
  Pie,
  PieChart,
  ResponsiveContainer,
  Tooltip,
  XAxis,
  YAxis,
} from "recharts";
import { categoryLook } from "@/components/category-icons";
import { IconTile } from "@/components/IconTile";
import { textLink } from "@/components/styles";
import { reportCsvUrl } from "@/features/reports/api";
import { cardElementId } from "@/features/reports/cards";
import { CardSlot } from "@/features/reports/CardSlot";
import {
  ACCENT,
  LINE,
  REST_SLICE,
  SLICE_COLORS,
  tick,
  tooltipStyle,
  type LegendItem,
} from "@/features/reports/chart-style";
import { ChartLegend } from "@/features/reports/ChartLegend";
import {
  paceAxis,
  paceNames,
  paceRows,
  paceSummary,
  type Pace as PaceData,
  type PaceRow,
} from "@/features/reports/pace";
import { byPlottedValue } from "@/features/reports/tooltip-order";
import { DataTable, drillButton } from "@/features/reports/DataTable";
import { DonutCentre } from "@/features/reports/DonutCentre";
import { TableToggle } from "@/features/reports/PeerVisuals";
import { SpendingPeers } from "@/features/reports/SpendingPeers";
import {
  barRows,
  donutSlices,
  merchantSlices,
} from "@/features/reports/spending-chart";
import { ViewCard } from "@/features/reports/ViewCard";
import {
  categoryDrill,
  groupDrill,
  merchantDrill,
  type OnDrill,
  type SectionProps,
} from "@/features/reports/drill";
import type { Report } from "@/features/reports/api";
import { text } from "@/features/reports/text";
import {
  useMerchantsView,
  useReportParams,
  useSpendingView,
  type ReportParams,
  type SpendingView,
} from "@/features/reports/url-state";
import { defaultCards, shownKeys, type CardState } from "@/lib/card-layouts";
import { formatMoney, formatMoneyCompact } from "@/lib/money";

type Spending = NonNullable<Report["spending"]>;
type Line = NonNullable<Spending["groups"]>[number];

const cents = (v: string | undefined) => Math.round(Number(v ?? 0) * 100);

const th =
  "px-2 py-2 text-right font-medium whitespace-nowrap last:pr-0 tabular-nums";
const td = "px-2 py-2 text-right whitespace-nowrap tabular-nums last:pr-0";

/**
 * Each group's spending, previous period, change, and 12-month average; a group opens to its
 * categories. A name opens its transactions. `compare` off leaves only the amounts (a tag's page has
 * no previous period).
 */
export function GroupsTable({
  compare = true,
  groups,
  currency,
  params,
  nameOf,
  onDrill,
}: {
  compare?: boolean;
  groups: Line[];
  currency: string;
  params: ReportParams;
  nameOf: (key: string | undefined) => string;
  onDrill: OnDrill;
}) {
  const [open, setOpen] = useState<Set<string>>(new Set());
  if (groups.length === 0)
    return <p className="text-sm text-ink/70">{text.section.empty}</p>;
  const money = (v: string | undefined) => formatMoney(v ?? "0", currency);
  const change = (line: Line) =>
    formatMoney(
      ((cents(line.amount) - cents(line.previous)) / 100).toFixed(2),
      currency,
      { signed: true },
    );
  const average = (line: Line) =>
    line.monthlyAverage == null
      ? text.incomeSpending.noRate
      : money(line.monthlyAverage);
  const toggle = (key: string) =>
    setOpen((now) => {
      const next = new Set(now);
      if (next.has(key)) next.delete(key);
      else next.add(key);
      return next;
    });

  const numbers = (line: Line) => (
    <>
      <td className={td}>{money(line.amount)}</td>
      {compare && (
        <>
          <td className={td}>{money(line.previous)}</td>
          <td className={td}>{change(line)}</td>
          <td className={td}>{average(line)}</td>
        </>
      )}
    </>
  );

  return (
    <div className="overflow-x-auto">
      <table className="w-full border-collapse text-sm">
        <caption className="sr-only">{text.spending.groups}</caption>
        <thead>
          <tr className="border-b border-line text-ink/70">
            <th scope="col" className="py-2 pr-2 text-left font-medium">
              {text.spending.group}
            </th>
            <th scope="col" className={th}>
              {compare ? text.spending.amount : text.tag.amount}
            </th>
            {compare && (
              <>
                <th scope="col" className={th}>
                  {text.spending.previous}
                </th>
                <th scope="col" className={th}>
                  {text.spending.change}
                </th>
                <th scope="col" className={th}>
                  {text.spending.monthlyAverage}
                </th>
              </>
            )}
          </tr>
        </thead>
        <tbody>
          {groups.map((group) => {
            const key = group.key ?? "";
            const name = nameOf(key);
            const categories = group.categories ?? [];
            const expanded = open.has(key);
            return (
              <Fragment key={key}>
                <tr className="border-b border-line last:border-0">
                  <th
                    scope="row"
                    className="py-1.5 pr-2 text-left font-medium whitespace-nowrap"
                  >
                    <span className="flex items-center gap-1">
                      {categories.length > 0 ? (
                        <button
                          type="button"
                          aria-expanded={expanded}
                          aria-label={
                            expanded
                              ? text.spending.collapse(name)
                              : text.spending.expand(name)
                          }
                          onClick={() => toggle(key)}
                          className="-ml-1.5 grid size-8 shrink-0 place-items-center rounded-lg text-ink/70 hover:bg-ink/5 focus-visible:outline-2 focus-visible:outline-accent print:invisible"
                        >
                          <ChevronRight
                            aria-hidden
                            className={`size-4 transition-transform motion-reduce:transition-none ${expanded ? "rotate-90" : ""}`}
                          />
                        </button>
                      ) : (
                        <span className="w-6.5 shrink-0" />
                      )}
                      <IconTile picture={categoryLook(key).picture} size="sm" />
                      <button
                        type="button"
                        className={`${drillButton} ml-1.5`}
                        aria-label={text.spending.drill(name)}
                        onClick={() =>
                          onDrill(
                            groupDrill(params, key, {
                              title: name,
                              total: money(group.amount),
                            }),
                          )
                        }
                      >
                        {name}
                      </button>
                    </span>
                  </th>
                  {numbers(group)}
                </tr>
                {/* Collapsed rows stay in the page, hidden, so print shows every category. */}
                {categories.map((category) => {
                  const categoryName = nameOf(category.key);
                  return (
                    <tr
                      key={category.key}
                      className={`border-b border-line bg-ink/[0.02] last:border-0 ${expanded ? "" : "hidden print:table-row"}`}
                    >
                      <th
                        scope="row"
                        className="py-1.5 pr-2 pl-17 text-left font-normal whitespace-nowrap"
                      >
                        <span className="flex items-center gap-2.5">
                          <IconTile
                            picture={categoryLook(category.key).picture}
                            size="sm"
                          />
                          <button
                            type="button"
                            className={drillButton}
                            aria-label={text.spending.drill(categoryName)}
                            onClick={() =>
                              onDrill(
                                categoryDrill(params, category.key ?? "", {
                                  title: categoryName,
                                  total: money(category.amount),
                                }),
                              )
                            }
                          >
                            {categoryName}
                          </button>
                        </span>
                      </th>
                      {numbers(category)}
                    </tr>
                  );
                })}
              </Fragment>
            );
          })}
        </tbody>
      </table>
    </div>
  );
}

export function MerchantsTable({
  amountLabel = text.spending.amount,
  spending,
  currency,
  params,
  onDrill,
}: {
  amountLabel?: string;
  spending: Spending;
  currency: string;
  params: ReportParams;
  onDrill: OnDrill;
}) {
  const money = (v: string | undefined) => formatMoney(v ?? "0", currency);
  return (
    <DataTable
      caption={text.spending.topMerchants}
      head={[
        { value: text.spending.merchant },
        { value: amountLabel, numeric: true },
        { value: text.spending.count, numeric: true },
      ]}
      rows={(spending.topMerchants ?? []).map((m) => {
        const name = m.merchant ?? m.merchantKey ?? "";
        const key = m.merchantKey;
        return [
          {
            value: key ? (
              <button
                type="button"
                className={drillButton}
                aria-label={text.spending.drill(name)}
                onClick={() =>
                  onDrill(
                    merchantDrill(params, key, {
                      title: name,
                      total: money(m.spending),
                    }),
                  )
                }
              >
                {name}
              </button>
            ) : (
              name
            ),
          },
          { value: money(m.spending), numeric: true },
          { value: m.count ?? 0, numeric: true },
        ];
      })}
    />
  );
}

/** How faint the previous period's line is: the accent at low opacity, and dashed. */
const PREVIOUS_OPACITY = 0.45;

/**
 * Spending's running total through the period, with the previous period's as a faint dashed line,
 * lined up by position (day 1 with day 1, January with January), and the summary line above.
 */
function Pace({ pace, currency }: { pace: PaceData; currency: string }) {
  const rows = paceRows(pace, currency);
  if (rows.length === 0) return null;
  const [thisName, previousName] = paceNames(pace);
  const axis = paceAxis(pace);
  const hasPrevious = rows.some((r) => r.previous != null);
  const legend: LegendItem[] = [
    { label: thisName, color: ACCENT, line: true },
    ...(hasPrevious
      ? [
          {
            label: previousName,
            color: ACCENT,
            dashed: true,
            opacity: PREVIOUS_OPACITY,
          },
        ]
      : []),
  ];
  return (
    <div className="flex flex-col gap-3">
      <p className="text-sm">{paceSummary(pace, currency)}</p>
      <ChartLegend items={legend} />
      <figure aria-label={text.spending.pace.chartLabel} className="h-56">
        <ResponsiveContainer width="100%" height="100%">
          <LineChart
            data={rows}
            margin={{ top: 8, right: 8, bottom: 0, left: 0 }}
          >
            <CartesianGrid vertical={false} stroke={LINE} />
            <XAxis
              dataKey="position"
              type="number"
              domain={[1, rows.length]}
              ticks={axis.ticks}
              interval={0}
              tickFormatter={axis.label}
              tick={tick}
              stroke={LINE}
            />
            <YAxis
              tickFormatter={(v: number) => formatMoneyCompact(v, currency)}
              tick={tick}
              stroke={LINE}
              width={64}
            />
            <Tooltip
              {...tooltipStyle}
              labelStyle={{ display: "none" }}
              separator=": "
              itemSorter={byPlottedValue()}
              formatter={(_value, name, item) => {
                const row = item.payload as PaceRow;
                return name === "previous"
                  ? [row.previousShown, row.previousDateLabel]
                  : [row.currentShown, row.dateLabel];
              }}
            />
            <Line
              type="monotone"
              dataKey="previous"
              name="previous"
              stroke={ACCENT}
              strokeOpacity={PREVIOUS_OPACITY}
              strokeWidth={2}
              strokeDasharray="5 4"
              dot={false}
              isAnimationActive={false}
            />
            <Line
              type="monotone"
              dataKey="current"
              name="current"
              stroke={ACCENT}
              strokeWidth={2}
              dot={false}
              isAnimationActive={false}
            />
          </LineChart>
        </ResponsiveContainer>
      </figure>
    </div>
  );
}

/** The data behind the running-total chart: a row per position, both periods side by side. */
function PaceTable({ pace, currency }: { pace: PaceData; currency: string }) {
  const [thisName, previousName] = paceNames(pace);
  const none = text.spending.pace.noValue;
  return (
    <TableToggle
      caption={text.spending.pace.tableCaption}
      head={[
        { value: text.spending.pace.date },
        { value: thisName, numeric: true },
        { value: text.spending.pace.previousDate },
        { value: previousName, numeric: true },
      ]}
      rows={paceRows(pace, currency)
        // Days on the axis that neither line reaches yet have nothing to list.
        .filter((r) => r.current != null || r.previous != null)
        .map((r) => [
          { value: r.dateLabel ?? none },
          { value: r.currentShown ?? none, numeric: true },
          { value: r.previousDateLabel ?? none },
          { value: r.previousShown ?? none, numeric: true },
        ])}
    />
  );
}

/** One row of a bar list: a name (a button when it drills), its amount, and its bar. */
export type BarItem = {
  id: string;
  name: string;
  /** A picture before the row: the category's. */
  picture?: string;
  amount: string;
  /** Shown after the amount, e.g. the share or a transaction count. */
  detail?: string;
  width: number;
  previousWidth?: number;
  color: string;
  negative?: boolean;
  drillLabel?: string;
  onDrill?: () => void;
};

/**
 * Horizontal bars as plain HTML, so every bar's name is a real button (Tab and Enter drill in) and
 * every amount is printed, never only drawn.
 */
export function BarList({ label, items }: { label: string; items: BarItem[] }) {
  if (items.length === 0)
    return <p className="text-sm text-ink/70">{text.section.empty}</p>;
  return (
    <ul aria-label={label} className="flex flex-col gap-3">
      {items.map((item) => (
        <li key={item.id} className="flex items-center gap-3">
          {item.picture && <IconTile picture={item.picture} />}
          <div className="flex min-w-0 flex-1 flex-col gap-1.5">
            <div className="flex items-baseline justify-between gap-3 text-sm">
              {item.onDrill ? (
                <button
                  type="button"
                  className={`${drillButton} truncate text-left font-medium`}
                  aria-label={item.drillLabel}
                  onClick={item.onDrill}
                >
                  {item.name}
                </button>
              ) : (
                <span className="truncate font-medium">{item.name}</span>
              )}
              <span className="shrink-0 whitespace-nowrap tabular-nums">
                {item.amount}
                {item.detail && (
                  <span className="ml-2 text-ink/70">{item.detail}</span>
                )}
              </span>
            </div>
            <div
              aria-hidden
              className="relative h-2.5 rounded-full bg-ink/[0.04]"
            >
              {item.previousWidth != null && item.previousWidth > 0 && (
                <span
                  className="absolute inset-y-0 left-0 rounded-full bg-ink/15"
                  style={{ width: `${item.previousWidth * 100}%` }}
                />
              )}
              <span
                className={`absolute left-0 rounded-full ${
                  item.negative
                    ? "inset-y-0 border border-dashed border-ink/50"
                    : "inset-y-0.5"
                }`}
                style={{
                  width: `${Math.max(item.width * 100, 1)}%`,
                  background: item.negative ? undefined : item.color,
                }}
              />
            </div>
          </div>
        </li>
      ))}
    </ul>
  );
}

/**
 * Each group's spending as a bar, largest first, with the previous period as a light bar behind (left
 * out when `compare` is off).
 */
export function GroupBars({
  compare = true,
  spending,
  currency,
  params,
  nameOf,
  onDrill,
}: {
  compare?: boolean;
  spending: Spending;
  currency: string;
  params: ReportParams;
  nameOf: (key: string | undefined) => string;
  onDrill: OnDrill;
}) {
  const items = barRows(spending.groups ?? []).map((row): BarItem => {
    const name = nameOf(row.key);
    const amount = formatMoney(row.amount, currency);
    return {
      id: row.key,
      name,
      amount,
      detail:
        row.share == null
          ? text.spending.netRefund
          : text.spending.share(row.share),
      width: row.width,
      previousWidth: compare ? row.previousWidth : undefined,
      picture: categoryLook(row.key).picture,
      color: categoryLook(row.key).color,
      negative: row.cents < 0,
      drillLabel: text.spending.drill(name),
      onDrill: () =>
        onDrill(groupDrill(params, row.key, { title: name, total: amount })),
    };
  });
  return (
    <div className="flex flex-col gap-3">
      <BarList label={text.spending.barsLabel} items={items} />
      {compare && items.length > 0 && (
        <p className="text-sm text-ink/70">{text.spending.barsKey}</p>
      )}
    </div>
  );
}

/** Top merchants as bars, scaled to the largest. */
export function MerchantBars({
  spending,
  currency,
  params,
  onDrill,
}: {
  spending: Spending;
  currency: string;
  params: ReportParams;
  onDrill: OnDrill;
}) {
  const merchants = spending.topMerchants ?? [];
  const largest = Math.max(
    1,
    ...merchants.map((m) => Math.abs(cents(m.spending))),
  );
  const items = merchants.map((m, i): BarItem => {
    const name = m.merchant ?? m.merchantKey ?? "";
    const amount = formatMoney(m.spending ?? "0", currency);
    const key = m.merchantKey;
    return {
      id: key ?? `${name}-${i}`,
      name,
      amount,
      detail: `${m.count ?? 0} ${text.spending.count.toLowerCase()}`,
      width: Math.abs(cents(m.spending)) / largest,
      color: ACCENT,
      negative: cents(m.spending) < 0,
      drillLabel: text.spending.drill(name),
      onDrill: key
        ? () =>
            onDrill(merchantDrill(params, key, { title: name, total: amount }))
        : undefined,
    };
  });
  return <BarList label={text.spending.merchantsLabel} items={items} />;
}

/**
 * Each group's share of spending: the six largest as slices, the rest as Other. Slices drill on
 * click; the list beside the donut names every slice with its amount and share, and is what
 * keyboards and screen readers use.
 */
function Donut({
  spending,
  currency,
  params,
  nameOf,
  onDrill,
}: {
  spending: Spending;
  currency: string;
  params: ReportParams;
  nameOf: (key: string | undefined) => string;
  onDrill: OnDrill;
}) {
  const [hovered, setHovered] = useState<number | null>(null);
  const { slices, leftOut } = donutSlices(spending.groups ?? []);
  if (slices.length === 0)
    return <p className="text-sm text-ink/70">{text.section.empty}</p>;
  const totalCents = slices.reduce((sum, s) => sum + s.cents, 0);
  const data = slices.map((s) => {
    const name = s.key == null ? text.spending.other : nameOf(s.key);
    const amount = formatMoney(s.amount, currency);
    return {
      ...s,
      name,
      amount,
      picture: categoryLook(s.key).picture,
      color: categoryLook(s.key).color,
      drill:
        s.key == null
          ? undefined
          : () =>
              onDrill(
                groupDrill(params, s.key ?? "", { title: name, total: amount }),
              ),
    };
  });
  return (
    <div className="flex flex-col gap-3">
      <div className="flex flex-col items-center gap-6 sm:flex-row sm:items-center">
        <figure
          aria-label={text.spending.donutLabel}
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
                onClick={(_, index) => data[index]?.drill?.()}
                onMouseEnter={(_, index) => setHovered(index)}
                onMouseLeave={() => setHovered(null)}
              >
                {data.map((d) => (
                  <Cell
                    key={d.key ?? "other"}
                    fill={d.color}
                    className={d.drill ? "cursor-pointer" : undefined}
                  />
                ))}
              </Pie>
            </PieChart>
          </ResponsiveContainer>
          {hovered != null && data[hovered] ? (
            <DonutCentre
              size="lg"
              label={data[hovered].name}
              amount={data[hovered].amount}
              share={text.spending.share(data[hovered].share)}
            />
          ) : (
            <DonutCentre
              size="lg"
              label={text.spending.donutTotal}
              amount={formatMoney((totalCents / 100).toFixed(2), currency)}
            />
          )}
        </figure>
        <ul className="flex w-full min-w-0 flex-col gap-2 text-sm">
          {data.map((d) => (
            <li key={d.key ?? "other"} className="flex items-center gap-2.5">
              <span
                aria-hidden
                className="size-3 shrink-0 rounded"
                style={{ background: d.color }}
              />
              <IconTile picture={d.picture} size="sm" />
              {d.drill ? (
                <button
                  type="button"
                  className={`${drillButton} min-w-0 truncate text-left`}
                  aria-label={text.spending.drill(d.name)}
                  onClick={d.drill}
                >
                  {d.name}
                </button>
              ) : (
                <span
                  className="min-w-0 truncate"
                  title={text.spending.otherGroups(
                    (d.rest ?? []).map(nameOf).join(", "),
                  )}
                >
                  {d.name}
                  <span className="sr-only">
                    {` (${(d.rest ?? []).map(nameOf).join(", ")})`}
                  </span>
                </span>
              )}
              <span className="ml-auto shrink-0 whitespace-nowrap tabular-nums">
                {d.amount}
                <span className="ml-2 inline-block w-9 text-right text-ink/70">
                  {text.spending.share(d.share)}
                </span>
              </span>
            </li>
          ))}
        </ul>
      </div>
      {leftOut > 0 && (
        <p className="text-sm text-ink/70">{text.spending.leftOut(leftOut)}</p>
      )}
    </div>
  );
}

/**
 * Each top merchant's share of all spending, with the rest as a grey "Everything else", total
 * spending in the centre. A merchant slice drills on click, as its bar does; the list beside the
 * donut names every slice with its amount and share, and is what keyboards and screen readers use.
 */
function MerchantDonut({
  spending,
  currency,
  params,
  onDrill,
}: {
  spending: Spending;
  currency: string;
  params: ReportParams;
  onDrill: OnDrill;
}) {
  const [hovered, setHovered] = useState<number | null>(null);
  const { slices, leftOut } = merchantSlices(
    spending.topMerchants ?? [],
    spending.groups ?? [],
  );
  // Merchants that are all net refunds have no slice; say why rather than "nothing here".
  if (slices.length === 0)
    return (
      <p className="text-sm text-ink/70">
        {leftOut > 0
          ? text.spending.merchantsLeftOut(leftOut)
          : text.section.empty}
      </p>
    );
  const totalCents = slices.reduce((sum, s) => sum + s.cents, 0);
  const data = slices.map((s, i) => {
    const name = s.key == null ? text.spending.everythingElse : s.name;
    const amount = formatMoney(s.amount, currency);
    const key = s.key;
    return {
      ...s,
      id: key ?? "everything-else",
      name,
      amount,
      color: key == null ? REST_SLICE : SLICE_COLORS[i % SLICE_COLORS.length],
      drill:
        key == null || key === ""
          ? undefined
          : () =>
              onDrill(
                merchantDrill(params, key, { title: name, total: amount }),
              ),
    };
  });
  return (
    <div className="flex flex-col gap-3">
      <div className="flex flex-col items-center gap-6 sm:flex-row sm:items-center">
        <figure
          aria-label={text.spending.merchantsDonutLabel}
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
                onClick={(_, index) => data[index]?.drill?.()}
                onMouseEnter={(_, index) => setHovered(index)}
                onMouseLeave={() => setHovered(null)}
              >
                {data.map((d) => (
                  <Cell
                    key={d.id}
                    fill={d.color}
                    className={d.drill ? "cursor-pointer" : undefined}
                  />
                ))}
              </Pie>
            </PieChart>
          </ResponsiveContainer>
          {hovered != null && data[hovered] ? (
            <DonutCentre
              size="lg"
              label={data[hovered].name}
              amount={data[hovered].amount}
              share={text.spending.share(data[hovered].share)}
            />
          ) : (
            <DonutCentre
              size="lg"
              label={text.spending.donutTotal}
              amount={formatMoney((totalCents / 100).toFixed(2), currency)}
            />
          )}
        </figure>
        <ul
          aria-label={text.spending.merchantsDonutList}
          className="flex w-full min-w-0 flex-col gap-2 text-sm"
        >
          {data.map((d) => (
            <li key={d.id} className="flex items-center gap-2.5">
              <span
                aria-hidden
                className="size-3 shrink-0 rounded"
                style={{ background: d.color }}
              />
              {d.drill ? (
                <button
                  type="button"
                  className={`${drillButton} min-w-0 truncate text-left`}
                  aria-label={text.spending.drill(d.name)}
                  onClick={d.drill}
                >
                  {d.name}
                </button>
              ) : (
                <span className="min-w-0 truncate">{d.name}</span>
              )}
              <span className="ml-auto shrink-0 whitespace-nowrap tabular-nums">
                {d.amount}
                <span className="ml-2 inline-block w-9 text-right text-ink/70">
                  {text.spending.share(d.share)}
                </span>
              </span>
            </li>
          ))}
        </ul>
      </div>
      {leftOut > 0 && (
        <p className="text-sm text-ink/70">
          {text.spending.merchantsLeftOut(leftOut)}
        </p>
      )}
    </div>
  );
}

/**
 * The Spending tab as four cards under one heading, in the order `cards` gives: Where it went (the
 * group breakdown, with the section's Bars / Donut / Table view), Top merchants (its own remembered
 * view), Spending pace, and the comparison with households like yours. One section for the layout
 * and the CSV.
 */
export function SpendingSection({
  report,
  params,
  nameOf,
  onDrill,
  frame,
  peerContext,
  cards = defaultCards("reports.spending"),
}: SectionProps & {
  /** The cards in order; hidden ones are left out. */
  cards?: CardState[];
}) {
  // Inside the Reports page the views are controlled (the URL's wins, then the saved report's or
  // your layout's); on its own the section reads and writes the URL.
  const [urlView, setUrlView] = useSpendingView();
  const [urlMerchants, setUrlMerchants] = useMerchantsView();
  const [reportParams] = useReportParams();
  const headingId = useId();
  const currency = report.currency ?? "USD";
  const sp = report.spending ?? {};
  const shared = { currency, params, onDrill };
  const title = text.spending.title;
  const names = text.cards.names.spending;
  const drawn: Record<string, ReactNode> = {
    where_it_went: (
      <ViewCard
        title={names.where_it_went}
        view={frame?.view ?? urlView}
        onViewChange={(next) =>
          frame?.onViewChange
            ? frame.onViewChange(next)
            : setUrlView(next as SpendingView)
        }
        views={[
          {
            value: "bars",
            label: text.spending.bars,
            content: <GroupBars spending={sp} nameOf={nameOf} {...shared} />,
          },
          {
            value: "donut",
            label: text.spending.donut,
            content: <Donut spending={sp} nameOf={nameOf} {...shared} />,
          },
          {
            value: "table",
            label: text.section.table,
            content: (
              <GroupsTable
                groups={sp.groups ?? []}
                nameOf={nameOf}
                {...shared}
              />
            ),
          },
        ]}
      />
    ),
    merchants: (
      <ViewCard
        title={names.merchants}
        view={frame?.cardViews?.merchants ?? urlMerchants}
        onViewChange={(next) =>
          frame?.onCardViewChange
            ? frame.onCardViewChange("merchants", next)
            : setUrlMerchants(next as SpendingView)
        }
        views={[
          {
            value: "bars",
            label: text.spending.bars,
            content: <MerchantBars spending={sp} {...shared} />,
          },
          {
            value: "donut",
            label: text.spending.donut,
            content: <MerchantDonut spending={sp} {...shared} />,
          },
          {
            value: "table",
            label: text.section.table,
            content: <MerchantsTable spending={sp} {...shared} />,
          },
        ]}
      />
    ),
    pace: (
      <ViewCard title={names.pace}>
        {sp.pace && paceRows(sp.pace, currency).length > 0 ? (
          <div className="flex flex-col gap-4">
            <Pace pace={sp.pace} currency={currency} />
            <PaceTable pace={sp.pace} currency={currency} />
          </div>
        ) : (
          <p className="text-sm text-ink/70">{text.section.empty}</p>
        )}
      </ViewCard>
    ),
    compared: (
      <SpendingPeers
        params={params}
        context={peerContext}
        currency={currency}
        nameOf={nameOf}
        heading={names.compared}
        card
      />
    ),
  };
  return (
    <section
      aria-labelledby={headingId}
      data-section="spending"
      className="@container flex min-w-0 flex-col gap-4"
    >
      <div className="flex flex-wrap items-center justify-between gap-3 print:break-after-avoid">
        <h2 id={headingId} className="text-lg font-semibold">
          {title}
        </h2>
        <a
          href={reportCsvUrl("spending", reportParams)}
          download
          aria-label={text.section.exportCsvLabel(title)}
          className={`${textLink} inline-flex items-center gap-1.5 print:hidden`}
        >
          <Download className="size-4" aria-hidden />
          {text.section.exportCsv}
        </a>
      </div>
      {shownKeys(cards).map((key) => (
        <CardSlot key={key} id={cardElementId("spending", key)}>
          {drawn[key]}
        </CardSlot>
      ))}
    </section>
  );
}
