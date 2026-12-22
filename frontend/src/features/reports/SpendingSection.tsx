import { ChevronRight } from "lucide-react";
import { Fragment, useRef, useState, type KeyboardEvent } from "react";
import {
  CartesianGrid,
  Line,
  LineChart,
  ResponsiveContainer,
  Tooltip,
  XAxis,
  YAxis,
} from "recharts";
import { contrastRatio } from "@/components/category-icons";
import {
  ACCENT,
  LINE,
  tick,
  tooltipStyle,
} from "@/features/reports/chart-style";
import { DataTable, drillButton } from "@/features/reports/DataTable";
import { SectionCard } from "@/features/reports/SectionCard";
import {
  categoryDrill,
  groupDrill,
  merchantDrill,
  type OnDrill,
  type SectionProps,
} from "@/features/reports/drill";
import type { Report } from "@/features/reports/api";
import { text } from "@/features/reports/text";
import type { ReportParams } from "@/features/reports/url-state";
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
                          className="-ml-1.5 grid size-8 shrink-0 place-items-center rounded-lg text-ink/70 hover:bg-ink/5 focus-visible:outline-2 focus-visible:outline-accent"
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
                {expanded &&
                  categories.map((category) => {
                    const categoryName = nameOf(category.key);
                    return (
                      <tr
                        key={category.key}
                        className="border-b border-line bg-ink/[0.02] last:border-0"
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

function Subheading({ children }: { children: string }) {
  return <h3 className="text-[15px] font-semibold">{children}</h3>;
}

/** Spending by group and category, top merchants, a month-by-group heatmap, and the monthly trend. */
export function SpendingSection({
  report,
  params,
  nameOf,
  onDrill,
}: SectionProps) {
  const currency = report.currency ?? "USD";
  const sp = report.spending ?? {};
  const shared = { currency, params, onDrill };
  const tables = (
    <>
      <GroupsTable groups={sp.groups ?? []} nameOf={nameOf} {...shared} />
      <div className="flex flex-col gap-2">
        <Subheading>{text.spending.topMerchants}</Subheading>
        <MerchantsTable spending={sp} {...shared} />
      </div>
    </>
  );
  return (
    <SectionCard
      title={text.spending.title}
      csvSection="spending"
      chart={
        <div className="flex flex-col gap-7">
          {tables}
          <div className="flex flex-col gap-3">
            <Subheading>{text.spending.heatmap}</Subheading>
            <Heatmap spending={sp} nameOf={nameOf} {...shared} />
            <p className="text-sm text-ink/70">{text.spending.heatmapNote}</p>
          </div>
          <div className="flex flex-col gap-3">
            <Subheading>{text.spending.trend}</Subheading>
            <Trend spending={sp} currency={currency} />
          </div>
        </div>
      }
      table={
        <div className="flex flex-col gap-7">
          {tables}
          <div className="flex flex-col gap-2">
            <Subheading>{text.spending.monthsTable}</Subheading>
            <MonthsTable spending={sp} currency={currency} nameOf={nameOf} />
          </div>
        </div>
      }
    />
  );
}
