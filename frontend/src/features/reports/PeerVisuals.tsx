import type { LucideIcon } from "lucide-react";
import { useId, useState, type ReactNode } from "react";
import { Cell, Pie, PieChart, ResponsiveContainer, Tooltip } from "recharts";
import { tooltipStyle } from "@/features/reports/chart-style";
import {
  DataTable,
  type Cell as TableCell,
} from "@/features/reports/DataTable";
import { PeerTrack } from "@/components/PeerTrack";
import { text } from "@/features/reports/text";
import type { Strip } from "@/lib/peer-strip";
import { peersText } from "@/lib/peers-text";

/**
 * The section's figures as a table, behind a button so the card reads as a picture first. It
 * always prints, and screen readers reach it like any button-revealed content.
 */
export function TableToggle({
  caption,
  head,
  rows,
}: {
  caption: string;
  head: TableCell[];
  rows: TableCell[][];
}) {
  const [open, setOpen] = useState(false);
  const id = useId();
  return (
    <div className="flex flex-col gap-3">
      <button
        type="button"
        aria-expanded={open}
        aria-controls={id}
        onClick={() => setOpen((o) => !o)}
        className="self-start rounded text-sm font-medium text-accent hover:text-accent-dark focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent print:hidden"
      >
        {open ? text.peers.hideTable : text.peers.showTable}
      </button>
      <div id={id} className={open ? "" : "hidden print:block"}>
        <DataTable caption={caption} head={head} rows={rows} />
      </div>
    </div>
  );
}

/** Tiles side by side on one hairline grid, like the scorecard. */
export function TileGrid({
  children,
  columns = 2,
}: {
  children: ReactNode;
  columns?: 1 | 2;
}) {
  return (
    <div
      className={`grid gap-px overflow-hidden rounded-xl border border-line bg-line ${columns === 2 ? "sm:grid-cols-2" : ""}`}
    >
      {children}
    </div>
  );
}

/**
 * One tile: what it measures, its big number with an optional smaller unit, then whatever explains
 * it (a track, the comparison in words, a typical amount).
 */
export function StatTile({
  label,
  headline,
  unit,
  children,
}: {
  label: string;
  headline: string;
  unit?: string;
  children?: ReactNode;
}) {
  return (
    <div className="flex flex-col gap-2 bg-card p-4 sm:p-5">
      <span className="text-sm font-medium text-ink/70">{label}</span>{" "}
      <span className="flex items-baseline gap-1.5">
        <span className="text-[1.75rem] leading-tight font-semibold tracking-tight tabular-nums">
          {headline}
        </span>
        {unit && <span className="text-sm text-ink/70">{unit}</span>}
      </span>{" "}
      {children}
    </div>
  );
}

/** A row's picture: an icon on a colored tile. Debt and savings use their donut slice's color. */
export type ItemLook = {
  Icon: LucideIcon;
  background: string;
  foreground: string;
};

/**
 * The card's conclusion first, as Status Money put it: a short verdict ("You have more debt than
 * most couples 35–44") and one line of numbers under it.
 */
export function Verdict({
  headline,
  detail,
}: {
  headline: string;
  detail?: string;
}) {
  return (
    <div className="flex flex-col gap-0.5">
      <p className="text-lg leading-snug font-semibold">{headline}</p>
      {detail && <p className="text-sm text-ink/70">{detail}</p>}
    </div>
  );
}

/** The key for the bar rows: purple is you, gray is the group's typical or average amount. */
export function SeriesKey({ group }: { group: string }) {
  return (
    <div
      aria-hidden
      className="flex flex-wrap gap-x-4 gap-y-1 text-xs text-ink/70"
    >
      <span className="flex items-center gap-1.5">
        <span className="h-2 w-3 rounded-sm bg-accent" />
        {text.peers.you}
      </span>
      <span className="flex items-center gap-1.5">
        <span className="h-2 w-3 rounded-sm bg-ink/30" />
        {group}
      </span>
    </div>
  );
}

export type DonutSlice = {
  key: string;
  name: string;
  value: number;
  amount: string;
  color: string;
};

const percentFormat = new Intl.NumberFormat(undefined, {
  style: "percent",
  maximumFractionDigits: 0,
});

/** A slice's share of the total; a sliver reads "<1%", never "0%". */
const shareFormat = {
  format: (share: number) =>
    share > 0 && share < 0.005
      ? `<${percentFormat.format(0.01)}`
      : percentFormat.format(share),
};

/**
 * The household's own amounts by type as a donut, with the total in the middle and a legend that
 * names every slice with its amount and share (the legend is what screen readers use; the donut is
 * drawn only). Zero slices are left out.
 */
export function PeerDonut({
  label,
  slices,
  totalLabel,
  total,
}: {
  label: string;
  slices: DonutSlice[];
  totalLabel: string;
  total: string;
}) {
  const shown = slices.filter((s) => s.value > 0);
  if (shown.length === 0) return null;
  const sum = shown.reduce((a, s) => a + s.value, 0);
  return (
    <div className="flex flex-col items-center gap-5 @md:flex-row @md:items-center">
      <figure aria-hidden className="relative size-44 shrink-0">
        <ResponsiveContainer width="100%" height="100%">
          <PieChart>
            <Pie
              data={shown}
              dataKey="value"
              nameKey="name"
              innerRadius="64%"
              outerRadius="100%"
              paddingAngle={1}
              stroke="var(--color-card)"
              strokeWidth={2}
              isAnimationActive={false}
              rootTabIndex={-1}
            >
              {shown.map((s) => (
                <Cell key={s.key} fill={s.color} />
              ))}
            </Pie>
            <Tooltip
              {...tooltipStyle}
              formatter={(_value, _name, item) => {
                const s = item.payload as DonutSlice;
                return [
                  `${s.amount} (${shareFormat.format(s.value / sum)})`,
                  s.name,
                ];
              }}
            />
          </PieChart>
        </ResponsiveContainer>
        <figcaption className="pointer-events-none absolute inset-0 grid place-content-center text-center">
          <span className="text-xs text-ink/70">{totalLabel}</span>
          <span className="text-base font-semibold tabular-nums">{total}</span>
        </figcaption>
      </figure>
      <ul
        aria-label={label}
        className="flex w-full min-w-0 flex-col gap-2 text-sm @md:max-w-sm"
      >
        {shown.map((s) => (
          <li key={s.key} className="flex items-center gap-2.5">
            <span
              aria-hidden
              className="size-3 shrink-0 rounded"
              style={{ background: s.color }}
            />
            <span className="min-w-0 flex-1 truncate">{s.name}</span>
            <span className="tabular-nums">{s.amount}</span>
            <span className="w-10 text-right text-ink/70 tabular-nums">
              {shareFormat.format(s.value / sum)}
            </span>
          </li>
        ))}
      </ul>
    </div>
  );
}

/** Bar rows as a list; two columns once the list itself is wide (a full-width card). */
export function BarList({
  label,
  columns = 1,
  children,
}: {
  label?: string;
  columns?: 1 | 2;
  children: ReactNode;
}) {
  return (
    <div className="@container">
      <ul
        aria-label={label}
        className={`grid gap-x-10 border-t border-line ${columns === 2 ? "@3xl:grid-cols-2" : ""}`}
      >
        {children}
      </ul>
    </div>
  );
}

/**
 * One row, as Status Money drew them: an icon tile and the name, then the household's bar and the
 * group's bar on the card's shared scale, each with its amount at the start. A row the survey has
 * no figure for shows the amount alone, with no bars. Drawn bars are hidden from screen readers;
 * the amounts are text, and the section's table holds everything.
 */
export function BarRow({
  look,
  name,
  note,
  mine,
  typical,
  scale,
  amount,
  words,
}: {
  look: ItemLook;
  name: string;
  /** Beside the name, lighter: "(owners)". */
  note?: string;
  mine?: { value: number; label: string };
  /** The group's figure; with `mine`, the row draws both bars. */
  typical?: { value: number; label: string };
  scale: number;
  /** Shown at the right when the row has no bars. */
  amount?: string;
  /** A line under the name: a caveat, or the group's figures when nothing of yours compares. */
  words?: string | null;
}) {
  const width = (v: number) =>
    v > 0 ? `max(${(v / Math.max(scale, 1)) * 100}%, 2px)` : "0";
  const { Icon } = look;
  const bars = mine && typical;
  return (
    <li className="flex items-start gap-3 border-b border-line py-3">
      <span
        aria-hidden
        className="grid size-8 shrink-0 place-content-center rounded-lg"
        style={{ background: look.background, color: look.foreground }}
      >
        <Icon className="size-4" strokeWidth={2.25} />
      </span>
      <div className="flex min-w-0 flex-1 flex-col gap-1.5 @lg:flex-row @lg:items-center @lg:gap-4">
        <div className="flex min-w-0 flex-col @lg:w-44 @lg:shrink-0">
          <span className="flex items-baseline justify-between gap-3">
            <span className="text-[15px] font-medium">
              {name}
              {note && <span className="font-normal text-ink/70"> {note}</span>}
            </span>
            {!bars && amount && (
              <span className="text-[15px] tabular-nums @lg:hidden">
                {amount}
              </span>
            )}
          </span>
          {words && <span className="text-xs text-ink/70">{words}</span>}
        </div>
        {bars ? (
          <div className="grid min-w-0 flex-1 grid-cols-[6rem_1fr] items-center gap-x-3 gap-y-1">
            <span className="text-right text-sm font-medium tabular-nums">
              {mine.label}
            </span>
            <span aria-hidden className="h-2.5 rounded-full bg-ink/[0.05]">
              <span
                className="block h-full rounded-full bg-accent"
                style={{ width: width(mine.value) }}
              />
            </span>
            <span className="text-right text-sm text-ink/70 tabular-nums">
              {typical.label}
            </span>
            <span aria-hidden className="h-2.5 rounded-full bg-ink/[0.05]">
              <span
                className="block h-full rounded-full bg-ink/30"
                style={{ width: width(typical.value) }}
              />
            </span>
          </div>
        ) : (
          amount && (
            <span className="ml-auto hidden text-[15px] tabular-nums @lg:block">
              {amount}
            </span>
          )
        )}
      </div>
    </li>
  );
}

/**
 * One row on the shared peer strip: an icon tile and the name, then the strip ("You $X" over the
 * dot, the group's figures under it). The strip is hidden from screen readers, so its figures are
 * read from a visually hidden line. With no strip (no group figure), the amount shows alone.
 */
export function StripRow({
  look,
  name,
  note,
  words,
  strip,
  amount,
}: {
  look: ItemLook;
  name: string;
  /** Beside the name, lighter: "(owners)". */
  note?: string;
  /** A line under the name: a caveat, or a share in words. */
  words?: string | null;
  strip: Strip | null;
  /** Shown at the right when the row has no strip. */
  amount?: string;
}) {
  const { Icon } = look;
  return (
    <li className="flex items-start gap-3 border-b border-line py-3">
      <span
        aria-hidden
        className="grid size-8 shrink-0 place-content-center rounded-lg"
        style={{ background: look.background, color: look.foreground }}
      >
        <Icon className="size-4" strokeWidth={2.25} />
      </span>
      <div className="flex min-w-0 flex-1 flex-col gap-1.5 @lg:flex-row @lg:items-center @lg:gap-6">
        <div className="flex min-w-0 flex-col @lg:w-44 @lg:shrink-0">
          <span className="flex items-baseline justify-between gap-3">
            <span className="text-[15px] font-medium">
              {name}
              {note && <span className="font-normal text-ink/70"> {note}</span>}
            </span>
            {!strip && amount && (
              <span className="text-[15px] tabular-nums">{amount}</span>
            )}
          </span>
          {words && <span className="text-xs text-ink/70">{words}</span>}
        </div>
        {strip && (
          <div className="min-w-0 flex-1 px-1">
            <PeerTrack
              position={strip.position}
              labels={{ you: peersText.strip.you(strip.youAmount), median: "" }}
              ticks={strip.ticks}
              className="w-full"
            />
            <span className="sr-only">{strip.figures}</span>
          </div>
        )}
      </div>
    </li>
  );
}

/** A big-number tile's strip: "You $X" over the dot, the group's figures under it, and in words. */
export function TileStrip({
  strip,
  className = "w-full",
}: {
  strip: Strip;
  className?: string;
}) {
  return (
    <div className={className}>
      <PeerTrack
        position={strip.position}
        labels={{ you: peersText.strip.you(strip.youAmount), median: "" }}
        ticks={strip.ticks}
      />
      <span className="sr-only">{strip.figures}</span>
    </div>
  );
}
