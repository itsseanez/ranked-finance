/**
 * Each rank's background pattern, drawn in a 100 by 100 box around 50,50 in the crests' own flat
 * style: a few bold shapes taken from the rank's emblem, solid, with clean gaps. `back` sits behind
 * `front` at half its strength.
 */
export type RankPattern = { front: string; back?: string };

type Point = [number, number];
const turn = 2 * Math.PI;
const steps = (n: number) => Array.from({ length: n }, (_, i) => i);
/** The point `r` from the middle at `a` radians, clockwise from the top. */
const at = (r: number, a: number): Point => [
  50 + r * Math.sin(a),
  50 - r * Math.cos(a),
];
const pt = ([x, y]: Point) => `${x.toFixed(2)} ${y.toFixed(2)}`;
const closed = (points: Point[]) => `M${points.map(pt).join("L")}Z`;
/** `draw` once for each of `n` equal turns. */
const spin = (n: number, draw: (a: number) => string, offset = 0) =>
  steps(n)
    .map((i) => draw((turn * (i + offset)) / n))
    .join("");

/** Iron's bamboo: a few thick stalks, cut at their joints, with a leaf here and there. */
const stalk = (x: number, joint: number, half: number) =>
  steps(6)
    .map((k) => {
      const top = joint + k * 21 - 21;
      const [l, r, b] = [x - half, x + half, top + 19.4];
      return `M${l + 1.2} ${top}H${r - 1.2}Q${r} ${top} ${r} ${top + 1.2}Q${r - 0.7} ${top + 9.7} ${r} ${b - 1.2}Q${r} ${b} ${r - 1.2} ${b}H${l + 1.2}Q${l} ${b} ${l} ${b - 1.2}Q${l + 0.7} ${top + 9.7} ${l} ${top + 1.2}Q${l} ${top} ${l + 1.2} ${top}Z`;
    })
    .join("");
const leaf = (x: number, y: number, side: number) =>
  `M${x} ${y}Q${x + side * 4} ${y - 7} ${x + side * 14} ${y - 8}Q${x + side * 9} ${y} ${x} ${y}Z`;
const iron: RankPattern = {
  front:
    stalk(38, 15, 3.6) +
    stalk(64, 4, 3.6) +
    leaf(42.6, 56, 1) +
    leaf(59.4, 45, -1) +
    leaf(68.6, 66, 1),
  back: stalk(25, 8, 2.6) + stalk(51, 0, 2.6) + stalk(78, 12, 2.6),
};

/** Bronze's shuriken: one great throwing star, its blades swept as if it's spinning. */
const blade = (from: number, to: number, width: number) => (a: number) =>
  `M${pt(at(from, a))}Q${pt(at((from + to) / 2, a + 0.05))} ${pt(at(to, a + 0.42))}Q${pt(at((from + to) / 2.1, a + width * 0.9))} ${pt(at(from, a + width))}Z`;
const bronze: RankPattern = {
  front: spin(8, blade(9, 62, 0.62)),
  back: spin(8, blade(24, 70, 0.3), 0.62),
};

/** Silver's sakura: one whole blossom, its five notched petals open around the middle, and smaller
 * ones drifting behind it. */
const blossom = (cx: number, cy: number, size: number, tilt: number) => {
  const on = (r: number, a: number) =>
    pt([cx + size * r * Math.sin(a), cy - size * r * Math.cos(a)]);
  const petals = steps(5).map((i) => {
    const a = tilt + (turn * i) / 5;
    return `M${on(0.24, a)}C${on(0.42, a - 0.62)} ${on(0.8, a - 0.72)} ${on(1, a - 0.2)}L${on(0.84, a)}L${on(1, a + 0.2)}C${on(0.8, a + 0.72)} ${on(0.42, a + 0.62)} ${on(0.24, a)}Z`;
  });
  const r = size * 0.13;
  return `${petals.join("")}M${cx - r} ${cy}a${r} ${r} 0 1 0 ${2 * r} 0a${r} ${r} 0 1 0 ${-2 * r} 0Z`;
};
const silver: RankPattern = {
  front: blossom(54, 50, 20, 0),
  back:
    blossom(28, 36, 9, 0.4) +
    blossom(31, 67, 7, 0.9) +
    blossom(77, 31, 10, 0.2) +
    blossom(77, 71, 11, 0.7) +
    blossom(48, 20, 9, 0.5) +
    blossom(52, 82, 9, 0.1),
};

/** Gold's kiku: two rings of round-ended petals, the outer set between the inner. */
const kikuPetal = (from: number, to: number, half: number) => (a: number) =>
  `M${pt(at(from, a - half * 0.55))}L${pt(at(to, a - half))}Q${pt(at(to * 1.25, a))} ${pt(at(to, a + half))}L${pt(at(from, a + half * 0.55))}Z`;
const gold: RankPattern = {
  front: spin(16, kikuPetal(5, 15, 0.16)),
  back: spin(16, kikuPetal(22, 74, 0.16), 0.5),
};

/** Platinum's fan: rows of overlapping fans, each a solid rim over a solid heart. */
const fanBand = (x: number, y: number, outer: number, inner: number) =>
  `M${x - outer} ${y}A${outer} ${outer} 0 0 1 ${x + outer} ${y}H${x + inner}A${inner} ${inner} 0 0 0 ${x - inner} ${y}Z`;
const fans = (outer: number, inner: number) =>
  steps(10)
    .flatMap((row) =>
      steps(6).map((col) =>
        fanBand(col * 22 + (row % 2) * 11 - 5, 6 + row * 11, outer, inner),
      ),
    )
    .join("");
const platinum: RankPattern = { front: fans(10.4, 7.8), back: fans(5.8, 0.01) };

/** Diamond's cut: a brilliant seen from above, its table, star, and outer facets. */
const facets = (() => {
  const inner = (i: number) => at(15, (turn * (i + 0.5)) / 8);
  const star = (i: number) => at(29, (turn * i) / 8);
  const rim = (i: number) => at(74, (turn * (i + 0.5)) / 8);
  /** The facet pulled in around its own middle, which leaves the gap. */
  const cut = (points: Point[], by = 0.9) => {
    const [cx, cy] = [0, 1].map(
      (k) => points.reduce((sum, p) => sum + p[k], 0) / points.length,
    );
    return closed(
      points.map(([x, y]): Point => {
        const length = Math.hypot(x - cx, y - cy);
        const t = (length - by) / length;
        return [cx + (x - cx) * t, cy + (y - cy) * t];
      }),
    );
  };
  return {
    front:
      cut(steps(8).map(inner)) +
      steps(8)
        .map((i) => cut([star(i), inner(i), star(i + 1), rim(i)], 1.4))
        .join(""),
    back: steps(8)
      .map(
        (i) =>
          cut([inner(i - 1), star(i), inner(i)], 1.2) +
          cut([star(i), rim(i), rim(i - 1)], 1.8),
      )
      .join(""),
  };
})();

/** Master's katana: the diamonds left between the crossed cords of a sword's hilt. */
const hilt = (offset: number) =>
  steps(9)
    .flatMap((row) =>
      steps(9)
        .filter((col) => (row + col) % 2 === offset)
        .map((col) => {
          const [x, y] = [2 + col * 12, 2 + row * 12];
          return closed([
            [x, y - 10],
            [x + 10, y],
            [x, y + 10],
            [x - 10, y],
          ]);
        }),
    )
    .join("");
const master: RankPattern = {
  front: hilt(0),
  back: steps(9)
    .flatMap((row) =>
      steps(9)
        .filter((col) => (row + col) % 2 === 0)
        .map((col) => {
          const [x, y] = [2 + col * 12, 2 + row * 12];
          return closed([
            [x, y - 4],
            [x + 4, y],
            [x, y + 4],
            [x - 4, y],
          ]);
        }),
    )
    .join(""),
};

/** Grandmaster's asanoha: large six-pointed stars, every other blade solid. */
const asanoha = (() => {
  const side = 26;
  const high = (side * Math.sqrt(3)) / 2;
  const blades = (lit: number) =>
    steps(6)
      .flatMap((row) =>
        steps(6).flatMap((col) => {
          const cx =
            50 + (col - 2.5) * side + (row % 2 ? side / 2 : 0) - side / 2;
          const cy = 50 + (row - 2) * high;
          // Each star's six long diamonds, from its middle to its neighbors' edges.
          return steps(6)
            .filter((i) => i % 2 === lit)
            .map((i) => {
              const a = (turn * (i + 0.5)) / 6;
              const point = (r: number, b: number): Point => [
                cx + r * Math.sin(b),
                cy - r * Math.cos(b),
              ];
              return closed([
                point(1.4, a),
                point(7.6, a - 0.44),
                point(14, a),
                point(7.6, a + 0.44),
              ]);
            });
        }),
      )
      .join("");
  return { front: blades(0), back: blades(1) };
})();

/** Legend's light: broad rays from behind the shield, long and short by turns. */
const ray = (from: number, to: number, half: number) => (a: number) =>
  closed([
    at(from, a - half * 0.7),
    at(to, a - half),
    at(to, a + half),
    at(from, a + half * 0.7),
  ]);
const legend: RankPattern = {
  front: spin(16, ray(11, 75, 0.085)),
  back: spin(16, ray(20, 75, 0.05), 0.5),
};

export const rankPatterns: Record<string, RankPattern> = {
  iron,
  bronze,
  silver,
  gold,
  platinum,
  diamond: facets,
  master,
  grandmaster: asanoha,
  legend,
};
