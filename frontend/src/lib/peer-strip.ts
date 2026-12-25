import { peerCurve, type Curve, type CurveAxis } from "@/lib/peer-curve";
import type { PeerStandingView } from "@/lib/peers";
import { peersText } from "@/lib/peers-text";

/**
 * The one strip every comparison with other households is drawn on (peer cut points spec): your
 * dot with "You $X" over it and labelled ticks under it. Pure, and in `lib` because Home can't
 * import a Reports feature; callers pass their own formatter (whole dollars, or a percent).
 */

/** A labelled point under the strip, `at` 0–100. The group's own figure is the strong one. */
export type Tick = {
  at: number;
  amount: string;
  caption: string;
  strong: boolean;
};
export type Strip = {
  /** Where your dot sits, 0–100. */
  position: number;
  /** Your amount, formatted, when known. */
  youAmount?: string;
  ticks: Tick[];
  /** The same figures in words, since the strip is hidden from screen readers. */
  figures: string;
  /** The group's distribution, on rows built on percentiles that carry cut points. */
  curve?: Curve;
  /** The dollar (or percent) axis a curve row's dot and ticks are placed on. */
  axis?: CurveAxis;
};

const s = peersText.strip;

const capitalize = (words: string) =>
  words.charAt(0).toUpperCase() + words.slice(1);

/** "You $292,605; median $135,000; 10th $4,800, 90th $1,200,000", leaving out unknown parts. */
function words(
  youAmount: string | undefined,
  figure: string | undefined,
  spread: string[],
): string {
  const parts = [
    youAmount && s.you(youAmount),
    figure,
    spread.length > 0 && spread.join(", "),
  ].filter(Boolean) as string[];
  return capitalize(parts.join("; "));
}

/** A percentile row's points; `cuts` are the group's p1–p99 cut points, p1 first. */
export type PercentilePoints = {
  mine?: string;
  low?: string;
  median?: string;
  high?: string;
  cuts?: string[] | null;
};

/**
 * A percentile row. With the group's 99 cut points and your amount, a curve row (peer curves
 * spec): the group's distribution on an axis of amounts, your dot and the ticks where their amounts
 * fall. Without them, today's line: your dot at `position` and ticks at 10, 50, 90. Either way the
 * ticks are whichever of the 10th, median, and 90th are present; a $0 median still shows.
 */
export function percentileStrip(
  position: number,
  points: PercentilePoints,
  format: (raw: string) => string,
): Strip {
  const youAmount = points.mine != null ? format(points.mine) : undefined;
  const shaped =
    points.cuts?.length === 99 && points.mine != null
      ? peerCurve(points.cuts.map(Number), Number(points.mine))
      : null;
  const at = (
    raw: string | undefined,
    where: number,
    caption: string,
    strong: boolean,
  ): Tick[] =>
    raw != null
      ? [
          {
            at: shaped ? shaped.axis.at(Number(raw)) : where,
            amount: format(raw),
            caption,
            strong,
          },
        ]
      : [];
  const low = at(points.low, 10, s.low, false);
  const median = at(points.median, 50, s.median, true);
  const high = at(points.high, 90, s.high, false);
  const spread = [...low, ...high].map(
    (t) => `${t.caption.toLowerCase()} ${t.amount}`,
  );
  return {
    position: shaped ? shaped.axis.at(Number(points.mine)) : position,
    youAmount,
    ticks: shaped ? uncrowded(low, median, high) : [...low, ...median, ...high],
    figures: words(
      youAmount,
      median[0] && `${s.median.toLowerCase()} ${median[0].amount}`,
      spread,
    ),
    ...(shaped && { curve: shaped.curve, axis: shaped.axis }),
  };
}

/**
 * On a curve row the ticks sit where their amounts fall, so two can land close together. The
 * median (the group's own figure) keeps its label; a 10th or 90th near a labelled tick follows
 * `markTick`'s rule: within 10 only its line, within 20 its amount without the caption.
 */
function uncrowded(low: Tick[], median: Tick[], high: Tick[]): Tick[] {
  const placed = [...median];
  const fit = (tick: Tick): Tick => {
    const nearest = Math.min(
      Infinity,
      ...placed.map((t) => Math.abs(t.at - tick.at)),
    );
    const kept: Tick = {
      ...tick,
      amount: nearest < CROWDED ? "" : tick.amount,
      caption: nearest < SNUG ? "" : tick.caption,
    };
    if (kept.amount !== "") placed.push(kept);
    return kept;
  };
  const [lowFit, highFit] = [low.map(fit), high.map(fit)];
  return [...lowFit, ...median, ...highFit];
}

const figureCaptions = {
  average: s.average,
  median: s.median,
  medianHolders: s.medianHolders,
};

/**
 * One group figure with no spread (CE averages, debt holder medians): a $0-to-max scale, max being
 * the larger of you and the figure plus a quarter so neither sits at the end. Null when both are 0.
 */
export function figureStrip(
  mine: string,
  theirs: string,
  caption: keyof typeof figureCaptions,
  format: (raw: string) => string,
): Strip | null {
  const you = Math.max(Number(mine), 0);
  const group = Math.max(Number(theirs), 0);
  const scale = Math.max(you, group) * 1.25;
  if (!(scale > 0)) return null;
  const label = figureCaptions[caption];
  const youAmount = format(mine);
  const amount = format(theirs);
  const groupAt = Math.round((100 * group) / scale);
  // Near the left end the group's label would sit on "$0"; the track's start already reads as $0.
  const zero: Tick[] =
    groupAt >= 15
      ? [{ at: 0, amount: format("0"), caption: "", strong: false }]
      : [];
  return {
    position: Math.round((100 * you) / scale),
    youAmount,
    ticks: [...zero, { at: groupAt, amount, caption: label, strong: true }],
    figures: words(youAmount, `${label.toLowerCase()} ${amount}`, []),
  };
}

/** Closer than this (in strip points) to another tick, a marked tick draws its line only. */
const CROWDED = 10;
/** Closer than this, it keeps its amount but drops its caption ("Stretched" is wider than "40%"). */
const SNUG = 20;

/**
 * Adds a light tick at `at` (kept between 1 and 99, like the dot), such as the payments strip's
 * 40% mark. Within 10 of an existing tick it keeps only its line, within 20 only its amount, so
 * labels never overlap. The figures stay as they are; the caller says the mark in words.
 */
export function markTick(
  strip: Strip,
  at: number,
  amount: string,
  caption: string,
): Strip {
  const where = Math.min(Math.max(Math.round(at), 1), 99);
  const nearest = Math.min(
    Infinity,
    ...strip.ticks.map((t) => Math.abs(t.at - where)),
  );
  return {
    ...strip,
    ticks: [
      ...strip.ticks,
      {
        at: where,
        amount: nearest < CROWDED ? "" : amount,
        caption: nearest < SNUG ? "" : caption,
        strong: false,
      },
    ],
  };
}

/**
 * Where a standing puts the household's dot (low values on the left). "More than about X%" sits
 * at X; "less than about X%" at 100 − X; zero ("none") where the group's zeros are: on the 10th
 * tick when that is $0, else at the left end. The track keeps it between 1 and 99.
 */
export function trackPosition(s: PeerStandingView): number {
  const percent = s.percent ?? 0;
  // With the group's 10th at $0, the "$0" tick is where the zeros are: sit on it, not left of it.
  if (s.kind === "none") return s.low != null && Number(s.low) === 0 ? 10 : 1;
  return s.kind === "less" ? 100 - percent : percent;
}

/**
 * Marks an amount (such as 40% of income) where it falls on a curve row's axis. Past the axis's
 * right end the mark is left off: pinned to the end it would read as the group's maximum. A line
 * row has no axis of amounts, so it comes back unchanged.
 */
export function markValue(
  strip: Strip,
  value: number,
  amount: string,
  caption: string,
): Strip {
  if (!strip.axis || value > strip.axis.to) return strip;
  return markTick(strip, strip.axis.at(value), amount, caption);
}
