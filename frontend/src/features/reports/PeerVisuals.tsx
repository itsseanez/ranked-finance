import { useId, useState, type ReactNode } from "react";
import { Cell, Pie, PieChart, ResponsiveContainer } from "recharts";
import { DonutCentre } from "@/features/reports/DonutCentre";
import {
  DataTable,
  type Cell as TableCell,
} from "@/features/reports/DataTable";
import { Figures } from "@/components/Figures";
import { IconTile } from "@/components/IconTile";
import { PeerTrack, PeerTrackSpace } from "@/components/PeerTrack";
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
        className="self-start rounded text-sm font-medium text-accent underline decoration-accent-line underline-offset-4 hover:text-accent-dark focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent print:hidden"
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

/**
 * A percentile tile: what it measures, the percentile, and the sentence under it, with the strip
 * beside them once the tile is wide (a full-width card) and under them when it's narrow. The strip
 * carries the median, so there's no separate "Typical" line.
 */
export function PercentileTile({
  label,
  headline,
  unit,
  strip,
  children,
}: {
  label: string;
  headline: string;
  unit?: string;
  strip: Strip;
  /** Under the percentile: the sentence, and a caption when the tile names its own group. */
  children?: ReactNode;
}) {
  return (
    <div className="@container bg-card">
      <div className="grid gap-4 p-4 sm:p-5 @2xl:grid-cols-[minmax(0,18rem)_minmax(0,1fr)] @2xl:items-center @2xl:gap-10">
        <div className="flex flex-col gap-2">
          <span className="text-sm font-medium text-ink/70">{label}</span>
          <span className="flex items-baseline gap-1.5">
            <span className="text-[1.75rem] leading-tight font-semibold tracking-tight tabular-nums">
              {headline}
            </span>
            {unit && <span className="text-sm text-ink/70">{unit}</span>}
          </span>
          {children}
        </div>
        <TileStrip strip={strip} />
      </div>
    </div>
  );
}

/** A row's picture, and its plain color for a donut slice. */
export type ItemLook = {
  picture: string;
  color: string;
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
      {detail && (
        <p className="text-sm text-ink/70">
          <Figures text={detail} />
        </p>
      )}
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
  const [hovered, setHovered] = useState<number | null>(null);
  const shown = slices.filter((s) => s.value > 0);
  if (shown.length === 0) return null;
  const sum = shown.reduce((a, s) => a + s.value, 0);
  const active = hovered != null ? shown[hovered] : undefined;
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
              onMouseEnter={(_, index) => setHovered(index)}
              onMouseLeave={() => setHovered(null)}
            >
              {shown.map((s) => (
                <Cell key={s.key} fill={s.color} />
              ))}
            </Pie>
          </PieChart>
        </ResponsiveContainer>
        {active ? (
          <DonutCentre
            label={active.name}
            amount={active.amount}
            share={shareFormat.format(active.value / sum)}
          />
        ) : (
          <DonutCentre label={totalLabel} amount={total} />
        )}
      </figure>
      <ul
        aria-label={label}
        className="flex w-full min-w-0 flex-col gap-2 text-sm @md:flex-1"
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
 * One row on the shared peer strip: an icon tile and the name, then the strip ("You $X" over the
 * dot, the group's figures under it). The strip is hidden from screen readers, so its figures are
 * read from a visually hidden line. With no strip (no group figure), the amount shows alone.
 */
export function StripRow({
  look,
  inDonut = false,
  name,
  note,
  words,
  strip,
  amount,
}: {
  look: ItemLook;
  /** The row has a slice in the donut above, so a dot of the slice's color marks it. */
  inDonut?: boolean;
  name: string;
  /** Beside the name, lighter: "(owners)". */
  note?: string;
  /** A line under the name: a caveat, or a share in words. */
  words?: string | null;
  strip: Strip | null;
  /** Shown at the right when the row has no strip. */
  amount?: string;
}) {
  return (
    <li
      className={`flex gap-3 border-b border-line py-3 ${strip ? "items-start @lg:items-center" : "items-center"}`}
    >
      <IconTile picture={look.picture} />
      <div
        className={`flex min-w-0 flex-1 ${strip ? "flex-col gap-1.5 @lg:flex-row @lg:items-center @lg:gap-6" : "items-center gap-3"}`}
      >
        {/* With no strip, the name and words take the row and the amount sits centred at its end. */}
        <div
          className={`flex min-w-0 flex-col ${strip ? "@lg:w-44 @lg:shrink-0" : "flex-1"}`}
        >
          <span className="text-[15px] font-medium">
            {inDonut && (
              <span
                aria-hidden
                className="mr-2 inline-block size-2 rounded-full align-middle"
                style={{ backgroundColor: look.color }}
              />
            )}
            {name}
            {note && <span className="font-normal text-ink/70"> {note}</span>}
          </span>
          {words && (
            <span className="text-xs text-ink/70">
              <Figures text={words} />
            </span>
          )}
        </div>
        {strip && (
          <div className="min-w-0 flex-1 px-1">
            <PeerTrack
              position={strip.position}
              labels={{ you: peersText.strip.you(strip.youAmount) }}
              ticks={strip.ticks}
              curve={strip.curve}
              className="w-full"
            />
            <span className="sr-only">{strip.figures}</span>
          </div>
        )}
        {!strip && amount && (
          <span className="shrink-0 text-[15px] tabular-nums">{amount}</span>
        )}
        {/* Side by side, a row with no strip keeps a strip row's height. */}
        {!strip && <PeerTrackSpace className="hidden w-0 shrink-0 @lg:block" />}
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
        labels={{ you: peersText.strip.you(strip.youAmount) }}
        ticks={strip.ticks}
        curve={strip.curve}
      />
      <span className="sr-only">{strip.figures}</span>
    </div>
  );
}
