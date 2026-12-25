import { describe, expect, it } from "vitest";
import {
  figureStrip,
  markTick,
  markValue,
  percentileStrip,
  trackPosition,
} from "@/lib/peer-strip";

const fmt = (raw: string) => `$${Math.round(Number(raw))}`;

describe("percentileStrip", () => {
  it("percentileTicks", () => {
    const strip = percentileStrip(
      68,
      {
        mine: "292605.00",
        low: "4800.00",
        median: "135000.00",
        high: "1200000.00",
      },
      fmt,
    );
    expect(strip).toEqual({
      position: 68,
      youAmount: "$292605",
      ticks: [
        { at: 10, amount: "$4800", caption: "10th", strong: false },
        { at: 50, amount: "$135000", caption: "Median", strong: true },
        { at: 90, amount: "$1200000", caption: "90th", strong: false },
      ],
      figures: "You $292605; median $135000; 10th $4800, 90th $1200000",
    });
  });

  it("aZeroMedianShows", () => {
    const strip = percentileStrip(70, { median: "0.00" }, fmt);
    expect(strip.ticks).toEqual([
      { at: 50, amount: "$0", caption: "Median", strong: true },
    ]);
  });

  it("missingPointsAreLeftOut", () => {
    const strip = percentileStrip(40, { median: "8000.00" }, fmt);
    expect(strip.ticks).toHaveLength(1);
    expect(strip.youAmount).toBeUndefined();
    expect(strip.figures).toBe("Median $8000");
    expect(percentileStrip(40, { mine: "5.00" }, fmt)).toMatchObject({
      ticks: [],
      figures: "You $5",
    });
  });

  it("negativeAmounts", () => {
    const money = (raw: string) =>
      new Intl.NumberFormat("en-US", {
        style: "currency",
        currency: "USD",
        maximumFractionDigits: 0,
      }).format(Number(raw));
    const strip = percentileStrip(
      5,
      { mine: "-12000.00", low: "-50000.00", median: "1000.00" },
      money,
    );
    expect(strip.youAmount).toBe(money("-12000.00"));
    expect(strip.ticks[0].amount).toBe(money("-50000.00"));
    expect(strip.figures).not.toContain("NaN");
  });
});

describe("figureStrip", () => {
  it("figureStripScale", () => {
    expect(figureStrip("3410.00", "3900.00", "average", fmt)).toEqual({
      position: 70,
      youAmount: "$3410",
      ticks: [
        { at: 0, amount: "$0", caption: "", strong: false },
        { at: 80, amount: "$3900", caption: "Average", strong: true },
      ],
      figures: "You $3410; average $3900",
    });
    // The scale grows with you, so both marks stay on the strip.
    expect(figureStrip("9000.00", "3900.00", "average", fmt)).toMatchObject({
      position: 80,
    });
    expect(figureStrip("0.00", "0.00", "average", fmt)).toBeNull();
  });

  it("aSmallGroupFigureDropsTheZeroTick", () => {
    // You $900 vs an average of $100: the average sits at 9%, where "$0" would collide with it.
    expect(
      figureStrip("900.00", "100.00", "average", fmt)?.ticks.map((t) => t.at),
    ).toEqual([9]);
    expect(
      figureStrip("100.00", "0.00", "average", fmt)?.ticks.map((t) => t.amount),
    ).toEqual(["$0"]);
  });

  it("holderMedianCaption", () => {
    expect(figureStrip("0.00", "3000.00", "medianHolders", fmt)?.figures).toBe(
      "You $0; median (holders) $3000",
    );
  });
});

describe("markTick", () => {
  const base = percentileStrip(50, { median: "12.0" }, fmt);

  it("markTickAddsALabelledTick", () => {
    const marked = markTick(base, 70, "40%", "Stretched");
    expect(marked.ticks.at(-1)).toEqual({
      at: 70,
      amount: "40%",
      caption: "Stretched",
      strong: false,
    });
    expect(marked.figures).toBe(base.figures);
    expect(marked.ticks).toHaveLength(base.ticks.length + 1);
  });

  it("over40AtTheEnd", () => {
    const withHigh = percentileStrip(
      50,
      { low: "0", median: "12", high: "35" },
      fmt,
    );
    // Within 10 of the 90th tick: the line only, no label to collide.
    expect(markTick(withHigh, 99, "40%", "Stretched").ticks.at(-1)).toEqual({
      at: 99,
      amount: "",
      caption: "",
      strong: false,
    });
    expect(markTick(base, 150, "40%", "Stretched").ticks.at(-1)?.at).toBe(99);
    expect(markTick(base, -5, "40%", "Stretched").ticks.at(-1)?.at).toBe(1);
  });

  it("over40NearATickKeepsOnlyItsAmount", () => {
    // 61 is 11 from the median: "40%" fits, "Stretched" under it would run into "Median".
    expect(markTick(base, 61, "40%", "Stretched").ticks.at(-1)).toEqual({
      at: 61,
      amount: "40%",
      caption: "",
      strong: false,
    });
    expect(markTick(base, 70, "40%", "Stretched").ticks.at(-1)?.caption).toBe(
      "Stretched",
    );
  });
});

describe("trackPosition", () => {
  it("noneSitsOnTheZeroTick", () => {
    // With the group's 10th at $0, "none" sits on that "$0" tick, not left of it.
    expect(
      trackPosition({
        kind: "none",
        percent: 40,
        low: "0.00",
        high: "9000.00",
      }),
    ).toBe(10);
    // With no $0 tick, at the left end where the group's zeros are.
    expect(trackPosition({ kind: "none", percent: 5 })).toBe(1);
    expect(trackPosition({ kind: "none", percent: 5, low: "120.00" })).toBe(1);
  });
});

/** 99 cut points (p1 first) as strings, from a function of the percentile. */
const cutsOf = (f: (p: number) => number) =>
  Array.from({ length: 99 }, (_, i) => f(i + 1).toFixed(2));

describe("curve rows", () => {
  // Skewed: a median near the left and a long right tail.
  const skewed = cutsOf((p) => 150 * p ** 2);
  const points = {
    mine: "292605.00",
    low: skewed[9],
    median: skewed[49],
    high: skewed[89],
  };

  it("cutsMakeACurveRow", () => {
    const curved = percentileStrip(68, { ...points, cuts: skewed }, fmt);
    const line = percentileStrip(68, points, fmt);
    expect(curved.curve).toBeDefined();
    expect(curved.axis).toBeDefined();
    expect(curved.position).toBe(curved.axis!.at(292605));
    const median = curved.ticks.find((t) => t.strong)!;
    expect(median.at).toBeLessThan(50);
    expect(curved.ticks.map((t) => [t.amount, t.caption, t.strong])).toEqual(
      line.ticks.map((t) => [t.amount, t.caption, t.strong]),
    );
    expect(curved.figures).toBe(line.figures);
  });

  it("noCutsKeepsTheLine", () => {
    for (const strip of [
      percentileStrip(68, points, fmt),
      percentileStrip(68, { ...points, cuts: null }, fmt),
    ]) {
      expect(strip.curve).toBeUndefined();
      expect(strip.position).toBe(68);
      expect(strip.ticks.map((t) => t.at)).toEqual([10, 50, 90]);
    }
  });

  it("markValuePastTheAxisIsLeftOff", () => {
    const pct = (raw: string) => `${Number(raw)}%`;
    const ratio = (p95: number) =>
      percentileStrip(
        50,
        {
          mine: "12",
          low: "2",
          median: "10",
          high: String(p95 * 0.8),
          cuts: cutsOf((p) => (p95 * p) / 95),
        },
        pct,
      );
    const short = ratio(30);
    expect(markValue(short, 40, "40%", "Stretched").ticks).toHaveLength(
      short.ticks.length,
    );
    const long = ratio(60);
    expect(markValue(long, 40, "40%", "Stretched").ticks.at(-1)?.at).toBe(
      Math.round(long.axis!.at(40)),
    );
    // A line strip has no axis to place a value on.
    const line = percentileStrip(50, { mine: "12" }, pct);
    expect(markValue(line, 40, "40%", "Stretched")).toBe(line);
  });
});

describe("crowded curve ticks", () => {
  it("crowdedTicksDropTheirLabels", () => {
    // Net worth: p1 -$20,000, a long right tail, so the 10th ($4,800) lands next to the median.
    const cuts = Array.from({ length: 99 }, (_, i) => {
      const p = i + 1;
      return (
        p <= 10 ? -20000 + (p - 1) * 2755 : (p - 10) ** 4 * 2 + 4800
      ).toFixed(2);
    });
    const strip = percentileStrip(
      68,
      {
        mine: "292605.00",
        low: cuts[9],
        median: cuts[49],
        high: cuts[89],
        cuts,
      },
      fmt,
    );
    const [low, median, high] = strip.ticks;
    // The median is the group's figure and keeps its label; the 10th keeps only its line.
    expect(median.at - low.at).toBeLessThan(10);
    expect(median).toMatchObject({ amount: fmt(cuts[49]), caption: "Median" });
    expect(low).toMatchObject({ amount: "", caption: "" });
    expect(high.caption).toBe("90th");
    // The words still carry every figure.
    expect(strip.figures).toContain(`10th ${fmt(cuts[9])}`);
  });
});
