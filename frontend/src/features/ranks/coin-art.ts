/**
 * The line art on each rank's coin, drawn once in a 100 by 100 box around 50,50. Every coin has its
 * own engraving, edge, and dial shape, taken from the insignia in its middle.
 */
export type CoinArt = {
  /** The dial's outline, as [x, y] points. */
  dial: [number, number][];
  /** The engraving on the dial. */
  engraving: string[];
  /** The edge's dark cuts into the metal, and its raised, bright parts. */
  cuts: string;
  raised?: string;
};

const turn = 2 * Math.PI;
const steps = (n: number) => Array.from({ length: n }, (_, i) => i);
/** The point `r` from the middle at `a` radians, clockwise from the top. */
const at = (r: number, a: number): [number, number] => [
  50 + r * Math.sin(a),
  50 - r * Math.cos(a),
];
const pt = ([x, y]: [number, number]) => `${x.toFixed(2)} ${y.toFixed(2)}`;
const line = (points: [number, number][]) => `M${points.map(pt).join("L")}`;
const closed = (points: [number, number][]) => `${line(points)}Z`;
const dot = (r: number, a: number, size: number) => {
  const [x, y] = at(r, a);
  return `M${pt([x - size, y])}a${size} ${size} 0 1 0 ${2 * size} 0a${size} ${size} 0 1 0 ${-2 * size} 0Z`;
};

/** A closed curve whose distance from the middle is `radius` at each angle. */
const around = (radius: (a: number) => number, n = 240) =>
  steps(n).map((i) => at(radius((turn * i) / n), (turn * i) / n));
const polygon = (sides: number, r: number, offset = 0) =>
  steps(sides).map((i) => at(r, turn * ((i + offset) / sides)));
/** `strands` copies of a wave, each turned a little, so they weave: classic guilloché. */
const weave = (r: number, swing: number, waves: number, strands: number) =>
  steps(strands).map((s) =>
    closed(
      around(
        (a) => r + swing * Math.cos(waves * a + (turn * s) / strands),
        waves * 10,
      ),
    ),
  );

/** `n` cuts across the rim; `lean` slants them, like rope. */
const milled = (n: number, lean = 0, from = 45.2, to = 49) =>
  steps(n)
    .map((i) => line([at(from, (turn * i) / n), at(to, (turn * i) / n + lean)]))
    .join("");
/** `n` small Vs around the rim, pointing clockwise. */
const chevrons = (n: number) =>
  steps(n)
    .map((i) => {
      const a = (turn * i) / n;
      return line([at(44.6, a), at(46.6, a + 0.045), at(48.6, a)]);
    })
    .join("");
const beads = (n: number, size: number, r = 46.2) =>
  steps(n)
    .map((i) => dot(r, (turn * i) / n, size))
    .join("");

const round = around(() => 41.5, 120);

/**
 * Iron's bamboo: a grove of straight stalks, their joints at different heights. It stops behind the
 * insignia, whose cut-out rim would show it.
 */
const grove = steps(21).flatMap((i) => {
  const x = 10 + i * 4;
  const joint = 7 + ((i * 7) % 13);
  const stalk = (top: number, bottom: number) =>
    bottom > top
      ? `M${x - 1.2} ${top}V${bottom}M${x + 1.2} ${top}V${bottom}`
      : "";
  const behind = Math.abs(x - 50) < 20;
  return steps(7).map((k) => {
    const y = joint - 13 + k * 15;
    const [top, bottom] = [y + 0.8, y + 14.2];
    const knot =
      behind && y > 30 && y < 70 ? "" : `M${x - 1.8} ${y}H${x + 1.8}`;
    return behind
      ? stalk(top, Math.min(bottom, 30)) +
          stalk(Math.max(top, 70), bottom) +
          knot
      : stalk(top, bottom) + knot;
  });
});
/** Bronze's shuriken: blades sweeping out from the middle, as if it's spinning. */
const spin = steps(48).map((i) =>
  line(
    steps(9).map((k) => at(20.5 + k * 2.9, (turn * i) / 48 + k * k * 0.013)),
  ),
);
/** Silver's sakura: one blossom's outline, notched petals and all, opening outward. */
const blossom = steps(8).map((i) => {
  const r = 19 + i * 3.2;
  return closed(
    around((a) => {
      const petal = Math.abs(Math.cos(2.5 * a));
      const notch = Math.exp(-((1 - petal) ** 2) / 0.00025);
      return r * (0.74 + 0.27 * Math.sqrt(petal) - 0.05 * notch);
    }, 300),
  );
});
/** Gold's kiku: rings of long petals, each ring set between the petals of the last. */
const kiku = [
  { n: 16, from: 18, to: 33, half: 0.17 },
  { n: 16, from: 24, to: 40, half: 0.17 },
].flatMap(({ n, from, to, half }, layer) =>
  steps(n).flatMap((i) => {
    const mid = (turn * (i + layer / 2)) / n;
    const petal = (width: number, tip: number) =>
      line(
        steps(17).map((k) => {
          const t = (Math.PI * k) / 16;
          return at(
            from + (tip - from) * Math.sin(t) ** 0.6,
            mid - width * Math.cos(t),
          );
        }),
      );
    return [petal(half, to), petal(half * 0.55, to - 2.6)];
  }),
);
/** Platinum's fan: seigaiha, the overlapping fans of Japanese wave cloth. */
const fans = steps(17).flatMap((row) =>
  steps(10).map((col) => {
    const x = col * 11 + (row % 2) * 5.5;
    const y = 8 + row * 5.5;
    return [5.5, 3.8, 2.1]
      .map((r) => `M${x - r} ${y}A${r} ${r} 0 0 1 ${x + r} ${y}`)
      .join("");
  }),
);
/** Diamond's cut: only straight lines, crossing like the facets of a brilliant. */
const facets = [7, 9, 10].flatMap((skip) =>
  steps(24).map((i) =>
    line([at(40.5, (turn * i) / 24), at(40.5, (turn * (i + skip)) / 24)]),
  ),
);
/** Master's katana: the crossed cord wrapped around a sword's hilt. */
const cord = steps(27).flatMap((i) => {
  const c = -80 + i * 8;
  return [0, 2.2].map(
    (gap) =>
      `M${c + gap} 0L${c + gap + 60} 100M${c + gap + 60} 0L${c + gap} 100`,
  );
});
/** Master's guard: the four-lobed outline of a tsuba. */
const guard = around((a) => 31 + 11 * Math.abs(Math.cos(2 * a)) ** 0.75, 160);
/** Grandmaster's armor: rows of small laced plates, each row covering the seams of the last. */
const armor = steps(5).flatMap((row) => {
  const r = 20 + row * 4.4;
  const n = 40;
  return steps(n).map((i) => {
    const a = (turn * (i + (row % 2) / 2)) / n;
    const w = turn / n / 2.5;
    return `${line([at(r, a - w), at(r + 3, a - w)])}Q${pt(at(r + 4.6, a))} ${pt(at(r + 3, a + w))}L${pt(at(r, a + w))}Z`;
  });
});

export const coinArt: Record<string, CoinArt> = {
  iron: { dial: round, engraving: grove, cuts: milled(36) },
  bronze: {
    dial: polygon(8, 43, 0.5),
    engraving: spin,
    cuts: milled(72, 0.07, 46.2),
  },
  silver: {
    dial: round,
    engraving: blossom,
    cuts: beads(60, 1.55),
    raised: beads(60, 1.05),
  },
  gold: { dial: round, engraving: kiku, cuts: milled(120) },
  platinum: {
    dial: polygon(6, 43),
    engraving: fans,
    cuts: milled(120, 0, 46.8),
  },
  diamond: {
    dial: polygon(12, 42.5),
    engraving: facets,
    cuts: closed(steps(96).map((i) => at(i % 2 ? 45 : 49, (turn * i) / 96))),
  },
  master: {
    dial: guard,
    engraving: cord,
    cuts: milled(80, 0.08) + milled(80, -0.08),
  },
  grandmaster: {
    dial: round,
    engraving: armor,
    cuts: milled(144) + beads(12, 2.6),
    raised: beads(12, 1.9),
  },
  // Legend's is the finest weave of them all, inside a ring of its shield's chevrons.
  legend: {
    dial: round,
    engraving: [...weave(34.2, 3.4, 36, 4), ...weave(20, 10.4, 12, 8)],
    cuts: chevrons(60),
  },
};

/** The dial's outline for an SVG path, and for CSS `clip-path`. */
export const dialPath = (art: CoinArt) => closed(art.dial);
export const dialClip = (art: CoinArt) =>
  `polygon(${art.dial.map(([x, y]) => `${x.toFixed(2)}% ${y.toFixed(2)}%`).join(",")})`;
