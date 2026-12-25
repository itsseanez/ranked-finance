import type { Tick } from "@/lib/peer-strip";

/** Where a tick's label sits: centred, or aligned inward at the 10th / 90th and the ends. */
function align(at: number): string {
  return at <= 10
    ? "-translate-x-0 items-start"
    : at >= 90
      ? "-translate-x-full items-end"
      : "-translate-x-1/2 items-center";
}

/**
 * 5C's percentile track: a purple track from the lowest to the highest household in the group, a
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
 */
export function PeerTrack({
  position: raw,
  median = true,
  labels,
  ticks,
  className = "",
}: {
  position: number;
  median?: boolean;
  labels?: { you: string; median?: string };
  ticks?: Tick[];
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
      <div className={`relative ${compact ? "h-3.5" : "mb-2 h-4"}`}>
        <div
          className={`absolute inset-x-0 top-1/2 -translate-y-1/2 rounded-full bg-accent-track ${compact ? "h-1" : "h-1.5"}`}
        />
        {showMedian && (
          <div
            className={`absolute top-0 left-1/2 w-0.5 -translate-x-1/2 bg-ink/60 ${compact ? "h-3.5" : "h-4"}`}
          />
        )}
        {ticks?.map((tick) => (
          <div
            key={`${tick.at}-${tick.caption}`}
            className={`absolute w-0.5 -translate-x-1/2 ${tick.strong ? "top-0 h-4 bg-ink/60" : "top-1/2 h-2 -translate-y-1/2 bg-ink/25"}`}
            style={{ left: `${tick.at}%` }}
          />
        ))}
        <div
          className={`absolute top-1/2 -translate-x-1/2 -translate-y-1/2 rounded-full border-2 border-accent bg-card ${compact ? "size-3.5 p-px" : "size-5 p-0.5"}`}
          style={{ left: `${position}%` }}
        >
          <div className="size-full rounded-full bg-accent" />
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
