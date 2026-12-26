import { describe, expect, it } from "vitest";
import { peerCurve } from "@/lib/peer-curve";

/** 99 cut points, p1 first, from a function of the percentile (1–99). */
const cutsOf = (f: (p: number) => number) =>
  Array.from({ length: 99 }, (_, i) => f(i + 1));
const cut = (cuts: number[], p: number) => cuts[p - 1];

/** The standard normal quantile, by bisection on an erf approximation (test fixture only). */
function z(q: number): number {
  const erf = (x: number) => {
    const t = 1 / (1 + 0.3275911 * Math.abs(x));
    const y =
      1 -
      ((((1.061405429 * t - 1.453152027) * t + 1.421413741) * t - 0.284496736) *
        t +
        0.254829592) *
        t *
        Math.exp(-x * x);
    return x >= 0 ? y : -y;
  };
  const cdf = (x: number) => 0.5 * (1 + erf(x / Math.SQRT2));
  let lo = -6;
  let hi = 6;
  for (let i = 0; i < 60; i++) {
    const mid = (lo + hi) / 2;
    if (cdf(mid) < q) lo = mid;
    else hi = mid;
  }
  return (lo + hi) / 2;
}

const peak = (points: [number, number][]) =>
  points.reduce((best, p) => (p[1] > best[1] ? p : best));

const allFinite = (r: ReturnType<typeof peerCurve>) =>
  [
    r.axis.from,
    r.axis.to,
    ...r.curve.points.flat(),
    ...(r.curve.zero ? [r.curve.zero.at, r.curve.zero.share] : []),
  ].every(Number.isFinite);

// A net worth group: negative at the bottom, several exact $0 cut points, a long right tail.
const netWorth = cutsOf((p) =>
  p <= 5 ? -20000 + (p - 1) * 4000 : p <= 9 ? 0 : (p - 9) ** 2 * 120,
);

describe("peerCurve", () => {
  it("skewedGroupPeaksLeft", () => {
    const cuts = cutsOf((p) => 1000 * p ** 2);
    const { axis, curve } = peerCurve(cuts, 2_000_000);
    expect(peak(curve.points)[0]).toBeLessThan(50);
    expect(axis.at(cut(cuts, 50))).toBeLessThan(50);
  });

  it("symmetricGroupPeaksInTheMiddle", () => {
    const cuts = cutsOf((p) => 50 + 15 * z(p / 100));
    const { curve } = peerCurve(cuts, 50);
    const x = peak(curve.points)[0];
    expect(x).toBeGreaterThanOrEqual(40);
    expect(x).toBeLessThanOrEqual(60);
  });

  it("zeroRunIsABar", () => {
    const cuts = cutsOf((p) => (p <= 40 ? 0 : (p - 40) * 100));
    const { curve } = peerCurve(cuts, 1500);
    expect(curve.zero).not.toBeNull();
    expect(curve.zero!.share).toBeCloseTo(0.4);
    expect(curve.zero!.at).toBe(1);
    expect(curve.points.length).toBeGreaterThan(0);
    for (const [x] of curve.points) expect(x).toBeGreaterThanOrEqual(1);
  });

  it("allZeroCutsAreOnlyABar", () => {
    const r = peerCurve(
      cutsOf(() => 0),
      0,
    );
    expect(r.curve.points).toEqual([]);
    expect(r.curve.zero!.share).toBeCloseTo(0.99);
    expect(allFinite(r)).toBe(true);
    expect(Number.isFinite(r.axis.at(0))).toBe(true);
  });

  it("zerosInsideTheHillAreJoined", () => {
    const r = peerCurve(netWorth, 50000);
    expect(r.curve.zero).toBeNull();
    expect(r.curve.points.length).toBeGreaterThan(0);
    expect(allFinite(r)).toBe(true);
  });

  it("mineAboveTheAxisSitsAtTheEnd", () => {
    const { axis } = peerCurve(netWorth, 40_000_000);
    expect(axis.to).toBe(cut(netWorth, 95));
    expect(axis.at(40_000_000)).toBe(99);
  });

  it("mineBelowP1StartsTheAxis", () => {
    const { axis } = peerCurve(netWorth, -50000);
    expect(axis.from).toBe(-50000);
    expect(axis.at(-50000)).toBe(1);
    expect(axis.at(0)).toBeGreaterThan(1);
    expect(axis.at(0)).toBeLessThan(99);
  });

  it("aTinyGapDoesNotFlattenTheHill", () => {
    const cuts = cutsOf((p) => 50000 + 15000 * z(p / 100));
    cuts[50] = cuts[49] + 0.01; // p51 one cent above p50
    const { curve } = peerCurve(cuts, 50000);
    expect(
      curve.points.filter(([, y]) => y > 0.2).length,
    ).toBeGreaterThanOrEqual(10);
  });

  it("equalCutPointsStayFinite", () => {
    const cuts = cutsOf((p) =>
      p >= 30 && p <= 35 ? 30000 : p >= 60 && p <= 70 ? 80000 : p * 1000 + 5000,
    ).sort((a, b) => a - b);
    const r = peerCurve(cuts, 40000);
    expect(allFinite(r)).toBe(true);
    for (const [, y] of r.curve.points) {
      expect(y).toBeGreaterThanOrEqual(0);
      expect(y).toBeLessThanOrEqual(1);
    }
  });

  it("evenlySpacedCutPointsDrawAFlatHill", () => {
    // Every 1% of the group spans the same $1,000, so the density is the same everywhere.
    const { curve } = peerCurve(
      cutsOf((p) => p * 1000),
      50000,
    );
    expect(curve.points.length).toBeGreaterThan(0);
    for (const [, y] of curve.points) expect(y).toBeGreaterThan(0.9);
  });

  it("theHillHasATruePeak", () => {
    // A lopsided group: its highest point is one point at the top, not a capped plateau.
    const { curve } = peerCurve(
      cutsOf((p) => 1000 * p ** 2),
      2_000_000,
    );
    expect(curve.points.filter(([, y]) => y >= 0.999)).toHaveLength(1);
  });

  it("aLongTailStaysVisible", () => {
    // Debt for a young group: 29% at $0, median ~$5,500, a tail to ~$435,000. Heights are the
    // square root of the density, so the thin tail still reads as part of the hill.
    const anchors: [number, number][] = [
      [29, 0],
      [30, 17],
      [50, 5532],
      [75, 48223],
      [90, 207722],
      [95, 283597],
      [99, 435625],
    ];
    const cuts = cutsOf((p) => {
      if (p <= 29) return 0;
      const k = anchors.findIndex(([q]) => q >= p);
      const [p1, v1] = anchors[k - 1];
      const [p2, v2] = anchors[k];
      return v1 + ((v2 - v1) * (p - p1)) / (p2 - p1);
    });
    const { curve } = peerCurve(cuts, 275616);
    const tail = curve.points.filter(([x]) => x >= 50);
    expect(tail.length).toBeGreaterThan(0);
    for (const [, y] of tail) expect(y).toBeGreaterThan(0.15);
  });
});
