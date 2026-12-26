/**
 * The group's real distribution from its p1–p99 cut points (peer curves spec), shaped for
 * PeerTrack. Never an assumed bell: the density between neighbouring cut points is 1% ÷ their gap,
 * smoothed by taking the slope of a monotone curve through the cumulative points. Pure.
 */

/** What PeerTrack draws for a distribution: x is 0–100 along the axis, y is 0–1 of the box. */
export type Curve = {
  /** The hill, left to right, as a polyline; empty when the group is only zeros. */
  points: [x: number, y: number][];
  /** The share of the group at exactly $0 below the hill (a run of zero cut points from p1), or null. */
  zero: { at: number; share: number } | null;
};
export type CurveAxis = {
  from: number;
  to: number;
  /** Where an amount sits along the axis, kept between 1 and 99 like the strip's dot. */
  at: (value: number) => number;
};

/** How many places along the axis the hill is measured at. */
const SAMPLES = 48;

/** The axis: from the smaller of p1 and your amount to p95, widened when that has no width. */
function axisFor(cuts: number[], mine: number): CurveAxis {
  const from = Math.min(cuts[0], mine);
  let to = cuts[94];
  if (!(to > from)) to = cuts[98];
  if (!(to > from)) to = from + 1;
  const at = (value: number) =>
    Math.min(Math.max((100 * (value - from)) / (to - from), 1), 99);
  return { from, to, at };
}

/**
 * Slopes at each knot for a monotone cubic through (xs, ys) (Fritsch–Carlson, with the weighted
 * harmonic mean of the neighbouring secants, so one tiny gap can't spill into its neighbours).
 */
function knotSlopes(xs: number[], ys: number[]): number[] {
  const n = xs.length;
  const h = xs.slice(1).map((x, i) => x - xs[i]);
  const delta = h.map((w, i) => (ys[i + 1] - ys[i]) / w);
  const d = new Array<number>(n);
  d[0] = delta[0];
  d[n - 1] = delta[n - 2];
  for (let k = 1; k < n - 1; k++) {
    const [d0, d1] = [delta[k - 1], delta[k]];
    if (d0 <= 0 || d1 <= 0) {
      d[k] = 0;
      continue;
    }
    const w1 = 2 * h[k] + h[k - 1];
    const w2 = h[k] + 2 * h[k - 1];
    d[k] = (w1 + w2) / (w1 / d0 + w2 / d1);
  }
  return d;
}

/** The cubic's slope at x (0 outside the knots, where we know nothing), never negative. */
function slopeAt(x: number, xs: number[], ys: number[], d: number[]): number {
  if (x < xs[0] || x > xs[xs.length - 1]) return 0;
  let k = 0;
  while (k < xs.length - 2 && x > xs[k + 1]) k++;
  const h = xs[k + 1] - xs[k];
  const t = (x - xs[k]) / h;
  const dy = ys[k + 1] - ys[k];
  // Derivative of the cubic Hermite segment, per unit of x.
  const slope =
    ((6 * t - 6 * t * t) * dy) / h +
    (3 * t * t - 4 * t + 1) * d[k] +
    (3 * t * t - 2 * t) * d[k + 1];
  return Math.max(slope, 0);
}

/** The axis and curve for 99 cut points (p1 first) and the household's amount. Pure. */
export function peerCurve(
  cuts: number[],
  mine: number,
): { axis: CurveAxis; curve: Curve } {
  const axis = axisFor(cuts, mine);

  // A run of exact zeros from p1 is a share at one amount, drawn as a bar, not part of the hill.
  let run = 0;
  while (run < cuts.length && cuts[run] === 0) run++;
  const zero = run > 0 ? { at: axis.at(0), share: run / 100 } : null;

  // Cumulative knots (cut, share at or below it); equal cut points join into one knot.
  const xs: number[] = [];
  const ys: number[] = [];
  const start = run > 0 ? run - 1 : 0;
  for (let i = start; i < cuts.length; i++) {
    const share = (i + 1) / 100;
    if (xs.length > 0 && cuts[i] <= xs[xs.length - 1]) {
      ys[ys.length - 1] = share;
    } else {
      xs.push(cuts[i]);
      ys.push(share);
    }
  }
  if (xs.length < 2) return { axis, curve: { points: [], zero } };

  const d = knotSlopes(xs, ys);
  const positions = Array.from(
    { length: SAMPLES },
    (_, i) => 1 + (98 * i) / (SAMPLES - 1),
  );
  const raw = positions.map((p) =>
    slopeAt(axis.from + ((axis.to - axis.from) * p) / 100, xs, ys, d),
  );
  const smooth = raw.map((_, i) => {
    const near = raw.slice(Math.max(i - 1, 0), i + 2);
    return near.reduce((a, b) => a + b, 0) / near.length;
  });

  // Scale to the highest sample, so the hill's real peak touches the top. A one-cent gap can't
  // spike it: the harmonic slopes keep a tiny gap from spilling into its neighbours. Heights are
  // the square root of the density (the maintainer, Dec 25, 2026): on a dollar axis a lopsided
  // group's tail would otherwise be ~2px, so it reads thicker than it is, but the peak and the
  // order of heights stay true.
  const top = Math.max(...smooth);
  if (!(top > 0)) return { axis, curve: { points: [], zero } };
  const points = positions.map(
    (x, i) => [x, Math.sqrt(smooth[i] / top)] as [number, number],
  );
  return { axis, curve: { points, zero } };
}
