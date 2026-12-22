import { ChevronRight } from "lucide-react";
import { Fragment, useRef, useState, type KeyboardEvent } from "react";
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
import { categoryLook, contrastRatio } from "@/components/category-icons";
import {
  ACCENT,
  LINE,
  tick,
  tooltipStyle,
} from "@/features/reports/chart-style";
import { DataTable, drillButton } from "@/features/reports/DataTable";
import { SectionCard } from "@/features/reports/SectionCard";
import { barRows, donutSlices } from "@/features/reports/spending-chart";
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
  useSpendingView,
  type ReportParams,
  type SpendingView,
} from "@/features/reports/url-state";
import {
  formatMoney,
  formatMoneyCompact,
  formatMonth,
  formatShortMonth,
} from "@/lib/money";
import { useAppliedTheme } from "@/lib/theme";

type Spending = NonNullable<Report["spending"]>;
type Line = NonNullable<Spending["groups"]>[number];

const cents = (v: string | undefined) => Math.round(Number(v ?? 0) * 100);

const th =
  "px-2 py-2 text-right font-medium whitespace-nowrap last:pr-0 tabular-nums";
const td = "px-2 py-2 text-right whitespace-nowrap tabular-nums last:pr-0";

/**
 * Each group's spending, previous period, change, and 12-month average; a group opens to its
 * categories. A name opens its transactions.
 */
function GroupsTable({
  groups,
  currency,
  params,
  nameOf,
  onDrill,
}: {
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
      <td className={td}>{money(line.previous)}</td>
      <td className={td}>{change(line)}</td>
      <td className={td}>{average(line)}</td>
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
              {text.spending.amount}
            </th>
            <th scope="col" className={th}>
              {text.spending.previous}
            </th>
            <th scope="col" className={th}>
              {text.spending.change}
            </th>
            <th scope="col" className={th}>
              {text.spending.monthlyAverage}
            </th>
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
                      <button
                        type="button"
                        className={drillButton}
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
                        className="py-2 pr-2 pl-8.5 text-left font-normal whitespace-nowrap"
                      >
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

function MerchantsTable({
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
  const money = (v: string | undefined) => formatMoney(v ?? "0", currency);
  return (
    <DataTable
      caption={text.spending.topMerchants}
      head={[
        { value: text.spending.merchant },
        { value: text.spending.amount, numeric: true },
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

// The heatmap's colors are computed here, so each cell's text color can be checked against its
// shade. The cell runs from the card color to the accent fill (the same purple in both themes).
const SHADE_TO = "#5B3FD6";
const THEMES = {
  light: { card: "#FFFFFF", text: ["#0A0A0A", "#FFFFFF", "#000000"] },
  dark: { card: "#16161B", text: ["#F4F4F5", "#FFFFFF", "#0A0A0A", "#000000"] },
};
const AA = 4.5;

function mix(from: string, to: string, t: number): string {
  const channel = (hex: string, i: number) =>
    parseInt(hex.slice(1 + i * 2, 3 + i * 2), 16);
  return `#${[0, 1, 2]
    .map((i) =>
      Math.round(channel(from, i) + (channel(to, i) - channel(from, i)) * t)
        .toString(16)
        .padStart(2, "0"),
    )
    .join("")}`;
}

/** The theme's text color if it meets AA on this shade, else the first that does, else the best. */
function readableOn(background: string, candidates: string[]): string {
  const passing = candidates.find((c) => contrastRatio(background, c) >= AA);
  if (passing) return passing;
  return candidates.reduce((best, c) =>
    contrastRatio(background, c) > contrastRatio(background, best) ? c : best,
  );
}

/**
 * Months across, groups down. Each cell prints its amount; its shade is its share of the largest
 * cell on screen. A cell where refunds beat purchases is dashed and neutral instead. Arrow keys move
 * between cells (one tab stop for the whole grid); Enter opens a cell's transactions.
 */
function Heatmap({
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
  const theme = THEMES[useAppliedTheme()];
  const months = spending.months ?? [];
  const groups = (spending.groups ?? [])
    .map((g) => g.key ?? "")
    .filter((key) => months.some((m) => m.byGroup?.[key] != null));
  const [active, setActive] = useState<[number, number]>([0, 0]);
  const cells = useRef(new Map<string, HTMLButtonElement>());
  if (groups.length === 0 || months.length === 0)
    return <p className="text-sm text-ink/70">{text.section.empty}</p>;

  const value = (r: number, c: number) =>
    Number(months[c]?.byGroup?.[groups[r]] ?? 0);
  let max = 0;
  for (let r = 0; r < groups.length; r++)
    for (let c = 0; c < months.length; c++) max = Math.max(max, value(r, c));
  const [row, col] = [
    Math.min(active[0], groups.length - 1),
    Math.min(active[1], months.length - 1),
  ];

  const move = (event: KeyboardEvent, r: number, c: number) => {
    const next: Record<string, [number, number]> = {
      ArrowRight: [r, c + 1],
      ArrowLeft: [r, c - 1],
      ArrowDown: [r + 1, c],
      ArrowUp: [r - 1, c],
      Home: [r, 0],
      End: [r, months.length - 1],
    };
    const target = next[event.key];
    if (!target) return;
    event.preventDefault();
    const nr = Math.max(0, Math.min(groups.length - 1, target[0]));
    const nc = Math.max(0, Math.min(months.length - 1, target[1]));
    setActive([nr, nc]);
    cells.current.get(`${nr}:${nc}`)?.focus();
  };

  return (
    <figure aria-label={text.spending.heatmapLabel} className="overflow-x-auto">
      <div
        className="grid gap-1 text-[13px]"
        style={{
          gridTemplateColumns: `minmax(7rem, max-content) repeat(${months.length}, minmax(4.75rem, 1fr))`,
        }}
      >
        <span aria-hidden className="sticky left-0 z-10 bg-card" />
        {months.map((m) => (
          <span
            key={m.month}
            aria-hidden
            className="px-1 pb-1 text-right text-xs whitespace-nowrap text-ink/70"
          >
            {m.month ? formatShortMonth(m.month) : ""}
          </span>
        ))}
        {groups.map((key, r) => {
          const name = nameOf(key);
          return (
            <Fragment key={key}>
              <span
                aria-hidden
                className="sticky left-0 z-10 flex items-center bg-card pr-3 font-medium whitespace-nowrap"
              >
                {name}
              </span>
              {months.map((m, c) => {
                const raw = m.byGroup?.[key] ?? "0";
                const amount = Number(raw);
                const shown = formatMoney(
                  Math.round(amount).toFixed(0),
                  currency,
                );
                const negative = amount < 0;
                const empty = amount === 0;
                const background =
                  negative || empty
                    ? undefined
                    : mix(theme.card, SHADE_TO, 0.08 + 0.84 * (amount / max));
                const month = m.month ?? "";
                return (
                  <button
                    key={month}
                    ref={(el) => {
                      if (el) cells.current.set(`${r}:${c}`, el);
                      else cells.current.delete(`${r}:${c}`);
                    }}
                    type="button"
                    tabIndex={r === row && c === col ? 0 : -1}
                    aria-label={text.spending.heatmapCell(
                      name,
                      formatMonth(month),
                      formatMoney(raw, currency),
                    )}
                    aria-disabled={empty || undefined}
                    onFocus={() => setActive([r, c])}
                    onKeyDown={(event) => move(event, r, c)}
                    onClick={() => {
                      if (empty) return;
                      onDrill(
                        groupDrill(
                          params,
                          key,
                          {
                            title: text.drill.inMonth(name, formatMonth(month)),
                            total: formatMoney(raw, currency),
                          },
                          month,
                        ),
                      );
                    }}
                    className={`h-10 rounded-md px-2 text-right whitespace-nowrap tabular-nums focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent ${
                      negative
                        ? "cursor-pointer border border-dashed border-ink/40 text-ink/70"
                        : empty
                          ? "cursor-default bg-ink/[0.03] text-ink/70"
                          : "cursor-pointer hover:ring-2 hover:ring-ink/30"
                    }`}
                    style={
                      background
                        ? {
                            background,
                            color: readableOn(background, theme.text),
                          }
                        : undefined
                    }
                  >
                    {shown}
                  </button>
                );
              })}
            </Fragment>
          );
        })}
      </div>
    </figure>
  );
}

function Trend({
  spending,
  currency,
}: {
  spending: Spending;
  currency: string;
}) {
  const data = (spending.months ?? []).map((m) => ({
    month: m.month ?? "",
    // For drawing only; every amount shown is the server's string.
    total: Number(m.total ?? 0),
    shown: formatMoney(m.total ?? "0", currency),
  }));
  if (data.length === 0) return null;
  return (
    <figure aria-label={text.spending.trendLabel} className="h-56">
      <ResponsiveContainer width="100%" height="100%">
        <LineChart
          data={data}
          margin={{ top: 8, right: 8, bottom: 0, left: 0 }}
        >
          <CartesianGrid vertical={false} stroke={LINE} />
          <XAxis
            dataKey="month"
            tickFormatter={(m: string) => (m ? formatShortMonth(m) : "")}
            tick={tick}
            stroke={LINE}
            minTickGap={16}
          />
          <YAxis
            tickFormatter={(v: number) => formatMoneyCompact(v, currency)}
            tick={tick}
            stroke={LINE}
            width={64}
          />
          <Tooltip
            {...tooltipStyle}
            labelFormatter={(m) => formatMonth(String(m))}
            formatter={(_value, _name, item) => [
              (item.payload as { shown: string }).shown,
              text.spending.total,
            ]}
          />
          <Line
            type="monotone"
            dataKey="total"
            stroke={ACCENT}
            strokeWidth={2}
            dot={data.length <= 24 ? { r: 3, fill: ACCENT } : false}
            isAnimationActive={false}
          />
        </LineChart>
      </ResponsiveContainer>
    </figure>
  );
}

function MonthsTable({
  spending,
  currency,
  nameOf,
}: {
  spending: Spending;
  currency: string;
  nameOf: (key: string | undefined) => string;
}) {
  const groups = (spending.groups ?? []).map((g) => g.key ?? "");
  return (
    <DataTable
      caption={text.spending.monthsTable}
      head={[
        { value: text.incomeSpending.month },
        ...groups.map((g) => ({ value: nameOf(g), numeric: true })),
        { value: text.spending.total, numeric: true },
      ]}
      rows={(spending.months ?? []).map((m) => [
        { value: m.month ? formatMonth(m.month) : "" },
        ...groups.map((g) => ({
          value: formatMoney(m.byGroup?.[g] ?? "0", currency),
          numeric: true,
        })),
        { value: formatMoney(m.total ?? "0", currency), numeric: true },
      ])}
    />
  );
}

/** One row of a bar list: a name (a button when it drills), its amount, and its bar. */
type BarItem = {
  id: string;
  name: string;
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
function BarList({ label, items }: { label: string; items: BarItem[] }) {
  if (items.length === 0)
    return <p className="text-sm text-ink/70">{text.section.empty}</p>;
  return (
    <ul aria-label={label} className="flex flex-col gap-3">
      {items.map((item) => (
        <li key={item.id} className="flex flex-col gap-1.5">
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
        </li>
      ))}
    </ul>
  );
}

/** Each group's spending as a bar, largest first, with the previous period as a light bar behind. */
function GroupBars({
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
      previousWidth: row.previousWidth,
      color: categoryLook(row.key).background,
      negative: row.cents < 0,
      drillLabel: text.spending.drill(name),
      onDrill: () =>
        onDrill(groupDrill(params, row.key, { title: name, total: amount })),
    };
  });
  return (
    <div className="flex flex-col gap-3">
      <BarList label={text.spending.barsLabel} items={items} />
      {items.length > 0 && (
        <p className="text-sm text-ink/70">{text.spending.barsKey}</p>
      )}
    </div>
  );
}

/** Top merchants as bars, scaled to the largest. */
function MerchantBars({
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
      color: categoryLook(s.key).background,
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
              >
                {data.map((d) => (
                  <Cell
                    key={d.key ?? "other"}
                    fill={d.color}
                    className={d.drill ? "cursor-pointer" : undefined}
                  />
                ))}
              </Pie>
              <Tooltip
                {...tooltipStyle}
                formatter={(_value, _name, item) => {
                  const d = item.payload as (typeof data)[number];
                  return [
                    `${d.amount} (${text.spending.share(d.share)})`,
                    d.name,
                  ];
                }}
              />
            </PieChart>
          </ResponsiveContainer>
          <figcaption
            aria-hidden
            className="pointer-events-none absolute inset-0 grid place-content-center text-center"
          >
            <span className="text-xs text-ink/70">
              {text.spending.donutTotal}
            </span>
            <span className="text-lg font-semibold tabular-nums">
              {formatMoney((totalCents / 100).toFixed(2), currency)}
            </span>
          </figcaption>
        </figure>
        <ul className="flex w-full min-w-0 flex-col gap-2 text-sm">
          {data.map((d) => (
            <li key={d.key ?? "other"} className="flex items-center gap-2.5">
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

function Subheading({ children }: { children: string }) {
  return <h3 className="text-[15px] font-semibold">{children}</h3>;
}

/**
 * Spending by group and category, top merchants, a month-by-group heatmap, and the monthly trend.
 * Bars and Donut draw the breakdown two ways; Table shows every number in rows.
 */
export function SpendingSection({
  report,
  params,
  nameOf,
  onDrill,
  frame,
}: SectionProps) {
  // Inside the Reports page the card is controlled (the URL's view wins, then your layout's);
  // on its own it reads and writes the URL.
  const [urlView, setUrlView] = useSpendingView();
  const currency = report.currency ?? "USD";
  const sp = report.spending ?? {};
  const shared = { currency, params, onDrill };
  const overTime = (
    <>
      <div className="flex flex-col gap-3">
        <Subheading>{text.spending.heatmap}</Subheading>
        <Heatmap spending={sp} nameOf={nameOf} {...shared} />
        <p className="text-sm text-ink/70">{text.spending.heatmapNote}</p>
      </div>
      <div className="flex flex-col gap-3">
        <Subheading>{text.spending.trend}</Subheading>
        <Trend spending={sp} currency={currency} />
      </div>
    </>
  );
  const merchants = (
    <div className="flex flex-col gap-3">
      <Subheading>{text.spending.topMerchants}</Subheading>
      <MerchantBars spending={sp} {...shared} />
    </div>
  );
  return (
    <SectionCard
      title={text.spending.title}
      csvSection="spending"
      dragHandle={frame?.dragHandle}
      menu={frame?.menu}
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
          content: (
            <div className="flex flex-col gap-7">
              <div className="flex flex-col gap-3">
                <Subheading>{text.spending.groups}</Subheading>
                <GroupBars spending={sp} nameOf={nameOf} {...shared} />
              </div>
              {merchants}
              {overTime}
            </div>
          ),
        },
        {
          value: "donut",
          label: text.spending.donut,
          content: (
            <div className="flex flex-col gap-7">
              <div className="flex flex-col gap-3">
                <Subheading>{text.spending.groups}</Subheading>
                <Donut spending={sp} nameOf={nameOf} {...shared} />
              </div>
              {merchants}
              {overTime}
            </div>
          ),
        },
        {
          value: "table",
          label: text.section.table,
          content: (
            <div className="flex flex-col gap-7">
              <GroupsTable
                groups={sp.groups ?? []}
                nameOf={nameOf}
                {...shared}
              />
              <div className="flex flex-col gap-2">
                <Subheading>{text.spending.topMerchants}</Subheading>
                <MerchantsTable spending={sp} {...shared} />
              </div>
              <div className="flex flex-col gap-2">
                <Subheading>{text.spending.monthsTable}</Subheading>
                <MonthsTable
                  spending={sp}
                  currency={currency}
                  nameOf={nameOf}
                />
              </div>
            </div>
          ),
        },
      ]}
    />
  );
}
