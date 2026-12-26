import type { Curve } from "@/lib/peer-curve";
import type { Tick } from "@/lib/peer-strip";

/** How far the hill rises in the curve's 0–100 box, leaving room for the line at the top. */
const HILL = 94;

/**
 * The group's distribution as an area under a line, from the bottom of its box (the baseline),
 * and the share at exactly $0 as a short solid bar. The box is stretched to the band.
 */
function CurveShape({ curve }: { curve: Curve }) {
  const y = (v: number) => 100 - v * HILL;
  const line = curve.points
    .map(([x, v], i) => `${i === 0 ? "M" : "L"}${x} ${y(v)}`)
    .join(" ");
  const first = curve.points[0];
  const last = curve.points.at(-1);
  return (
    <svg
      data-peer-curve
      viewBox="0 0 100 100"
      preserveAspectRatio="none"
      className="absolute inset-x-0 top-0 h-[calc(100%-0.625rem)] w-full overflow-visible"
    >
      {first && last && (
        <>
          <path
            d={`M${first[0]} 100 ${line.replace(/^M/, "L")} L${last[0]} 100 Z`}
            className="fill-accent-track"
          />
          <path
            d={line}
            className="fill-none stroke-accent"
            strokeWidth={1.5}
            strokeLinejoin="round"
            vectorEffect="non-scaling-stroke"
          />
        </>
      )}
      {curve.zero && (
        <rect
          x={curve.zero.at - 0.8}
          width={1.6}
          y={y(curve.zero.share)}
          height={curve.zero.share * HILL}
          className="fill-accent"
        />
      )}
    </svg>
  );
}

/** Where a tick's label sits: centred, or aligned inward at the 10th / 90th and the ends. */
function align(at: number): string {
  return at <= 10
    ? "-translate-x-0 items-start"
    : at >= 90
      ? "-translate-x-full items-end"
      : "-translate-x-1/2 items-center";
}

/**
 * 5C's percentile track: a track in the accent color from the lowest to the highest household in the group, a
 * dot where this household sits, and a tick at the median (the middle, by definition). It's drawn
 * only, so it's hidden from screen readers: whatever shows it also says the standing in words.
 *
 * `position` is a percentile (kept between 1 and 99 so the dot's ring stays inside the card).
 * `median: false` leaves the tick out, for a group whose median is $0: a tick there would read as a
 * typical balance. `labels` adds "You" over the dot and "Median" under the tick, as on the Ranks
 * page's cards; the compact form (a scorecard row) goes without.
 *
 * `labels.median` is only for the single median tick; with `ticks` leave it out.
 * `ticks` (the shared peer strip, `lib/peer-strip`) replaces the single median tick: each tick's
 * amount and caption sit under the strip ("$135,000 / Median"), the strong one with a tick line.
 *
 * `curve` (peer curves spec) draws the group's distribution instead of the flat track: the dot and
 * the tick lines stand on its baseline. The band is the same height with or without it, so a curve
 * row and a line row line up.
 */
export function PeerTrack({
  position: raw,
  median = true,
  labels,
  ticks,
  curve,
  className = "",
}: {
  position: number;
  median?: boolean;
  labels?: { you: string; median?: string };
  ticks?: Tick[];
  curve?: Curve;
  className?: string;
}) {
  const position = Math.min(Math.max(raw, 1), 99);
  // Near an end, the "You" label lines up with the dot's edge instead of overflowing the card.
  const edge =
    position < 8
      ? "-translate-x-2"
      : position > 92
        ? "-translate-x-[calc(100%-0.5rem)]"
        : "-translate-x-1/2";
  const compact = labels == null && ticks == null;
  const showMedian = ticks == null && median;
  const curved = curve != null && !compact;
  // On a curve the dot and ticks stand on the baseline; on the line they're centred on the track.
  const tickClass = (strong: boolean) =>
    curved
      ? strong
        ? "bottom-2.5 h-5 bg-ink/60"
        : "bottom-2.5 h-2.5 bg-ink/25"
      : strong
        ? "top-1/2 h-4 -translate-y-1/2 bg-ink/60"
        : "top-1/2 h-2 -translate-y-1/2 bg-ink/25";
  return (
    <div aria-hidden className={className}>
      {labels && (
        <div className="relative h-5 text-xs font-semibold text-accent">
          <span
            className={`absolute whitespace-nowrap ${edge}`}
            style={{ left: `${position}%` }}
          >
            {labels.you}
          </span>
        </div>
      )}
      <div className={`relative ${compact ? "h-3.5" : "mb-2 h-8"}`}>
        {curved ? (
          <>
            <CurveShape curve={curve} />
            <div className="absolute inset-x-0 bottom-2.5 h-px bg-accent/40" />
          </>
        ) : (
          <div
            className={`absolute inset-x-0 top-1/2 -translate-y-1/2 rounded-full bg-accent-track ${compact ? "h-1" : "h-1.5"}`}
          />
        )}
        {showMedian && (
          <div
            className={`absolute top-1/2 left-1/2 w-0.5 -translate-x-1/2 -translate-y-1/2 bg-ink/60 ${compact ? "h-3.5" : "h-4"}`}
          />
        )}
        {ticks?.map((tick) => (
          <div
            key={`${tick.at}-${tick.caption}`}
            className={`absolute w-0.5 -translate-x-1/2 ${tickClass(tick.strong)}`}
            style={{ left: `${tick.at}%` }}
          />
        ))}
        <div
          className={`absolute -translate-x-1/2 rounded-full border-2 border-accent bg-card ${curved ? "bottom-2.5 translate-y-1/2" : "top-1/2 -translate-y-1/2"} ${compact ? "size-3.5 p-px" : "size-5 p-0.5"}`}
          style={{ left: `${position}%` }}
        >
          <div className="size-full rounded-full bg-accent-line" />
        </div>
      </div>
      {ticks && ticks.length > 0 && (
        <div className="relative h-8 text-xs text-ink/70">
          {ticks
            .filter((tick) => tick.amount !== "")
            .map((tick) => (
              <span
                key={`${tick.at}-${tick.caption}`}
                className={`absolute flex flex-col whitespace-nowrap ${align(tick.at)}`}
                style={{ left: `${tick.at}%` }}
              >
                <span
                  className={`tabular-nums ${tick.strong ? "font-semibold text-ink" : ""}`}
                >
                  {tick.amount}
                </span>
                {tick.caption && <span>{tick.caption}</span>}
              </span>
            ))}
        </div>
      )}
      {labels?.median && showMedian && (
        <div className="relative h-4 text-xs text-ink/70">
          <span className="absolute left-1/2 -translate-x-1/2 whitespace-nowrap">
            {labels.median}
          </span>
        </div>
      )}
    </div>
  );
}

/**
 * The room a labelled `PeerTrack` takes ("You $X" row, the band, the labels row), empty, so a row
 * with no strip is the same height as one with a strip. Keep its heights in step with PeerTrack's.
 */
export function PeerTrackSpace({ className = "" }: { className?: string }) {
  return (
    <div aria-hidden className={className}>
      <div className="h-5" />
      <div className="mb-2 h-8" />
      <div className="h-8" />
    </div>
  );
}
