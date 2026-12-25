/**
 * Each rank's engraved pattern, drawn once in a 100 by 100 box around 50,50 and taken from its
 * insignia. It's etched into the enamel of the rank's crest and is the watermark on its banners.
 */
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
/** A closed curve whose distance from the middle is `radius` at each angle. */
const around = (radius: (a: number) => number, n = 240) =>
  steps(n).map((i) => at(radius((turn * i) / n), (turn * i) / n));

/** Iron's bamboo: a grove of straight stalks, their joints at different heights. */
const grove = steps(21).flatMap((i) => {
  const x = 10 + i * 4;
  const joint = ((i * 7) % 13) - 6;
  return steps(7).map((k) => {
    const y = joint + k * 15;
    return `M${x - 1.2} ${y + 0.8}V${y + 14.2}M${x + 1.2} ${y + 0.8}V${y + 14.2}M${x - 1.8} ${y}H${x + 1.8}`;
  });
});
/** Bronze's shuriken: blades sweeping out from the middle, as if it's spinning. */
const spin = steps(48).map((i) =>
  line(
    steps(9).map((k) => at(20.5 + k * 2.9, (turn * i) / 48 + k * k * 0.013)),
  ),
);
/** The blades' roots, every other one, so they don't crowd the middle. */
const spinMiddle = steps(24).map((i) =>
  line(steps(7).map((k) => at(5 + k * 2.6, (turn * i) / 24 - (6 - k) * 0.03))),
);
/** Silver's sakura: one blossom's outline, notched petals and all, opening outward. */
const petals = (from: number, count: number) =>
  steps(count).map((i) => {
    const r = from + i * 3.2;
    return closed(
      around((a) => {
        const petal = Math.abs(Math.cos(2.5 * a));
        const notch = Math.exp(-((1 - petal) ** 2) / 0.00025);
        return r * (0.74 + 0.27 * Math.sqrt(petal) - 0.05 * notch);
      }, 300),
    );
  });
const blossom = petals(19, 8);
const blossomMiddle = petals(3, 5);
/** Gold's kiku: rings of long petals, each ring set between the petals of the last. */
type PetalRing = { n: number; from: number; to: number; half: number };
const petalRings = (rings: PetalRing[]) =>
  rings.flatMap(({ n, from, to, half }, layer) =>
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
const kiku = petalRings([
  { n: 16, from: 18, to: 33, half: 0.17 },
  { n: 16, from: 24, to: 40, half: 0.17 },
]);
const kikuMiddle = [
  ...petalRings([{ n: 16, from: 5, to: 19, half: 0.17 }]),
  closed(around(() => 4, 40)),
];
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
const crossing = (skips: number[]) =>
  skips.flatMap((skip) =>
    steps(24).map((i) =>
      line([at(40.5, (turn * i) / 24), at(40.5, (turn * (i + skip)) / 24)]),
    ),
  );
const facets = crossing([7, 9, 10]);
const facetsMiddle = crossing([11]);
/** Master's katana: the crossed cord wrapped around a sword's hilt. */
const cord = steps(27).flatMap((i) => {
  const c = -80 + i * 8;
  return [0, 2.2].map(
    (gap) =>
      `M${c + gap} 0L${c + gap + 60} 100M${c + gap + 60} 0L${c + gap} 100`,
  );
});
/** Grandmaster's cloth: asanoha, the star lattice worn under a samurai's armor. */
const asanoha = (() => {
  const side = 13;
  const high = (side * Math.sqrt(3)) / 2;
  return steps(11).flatMap((row) =>
    steps(11).flatMap((col) => {
      // Lattice corners, with one right behind the helmet's middle.
      const x = 50 + (col - 5) * side + (row % 2 ? 0 : side / 2) - side / 2;
      const y = 50 + (row - 5) * high;
      const [a, b, up, down]: [number, number][] = [
        [x, y],
        [x + side, y],
        [x + side / 2, y - high],
        [x + side / 2, y + high],
      ];
      // Each triangle's edges, then its middle joined to its three corners.
      return [up, down].map((tip) => {
        const mid: [number, number] = [x + side / 2, y + (tip[1] - y) / 3];
        return closed([a, b, tip]) + line([a, mid, b]) + line([mid, tip]);
      });
    }),
  );
})();

/** Legend's light: rays from behind the winged shield, every third one cut short. */
const rays = steps(120).map((i) => {
  const a = (turn * i) / 120;
  return line([at(15, a), at(i % 3 === 1 ? 31 : 46, a)]);
});
/** The rays' beginnings: fewer nearer the middle, where they'd run together. */
const raysMiddle = steps(60).map((i) => {
  const a = (turn * i) / 60;
  return line([at(i % 2 ? 9 : 4, a), at(15, a)]);
});
const patterns: Record<string, string[]> = {
  iron: grove,
  bronze: [...spin, ...spinMiddle],
  silver: [...blossom, ...blossomMiddle],
  gold: [...kiku, ...kikuMiddle],
  platinum: fans,
  diamond: [...facets, ...facetsMiddle],
  master: cord,
  grandmaster: asanoha,
  legend: [...rays, ...raysMiddle],
};

/** Each pattern as one SVG path. */
export const rankEngravings: Record<string, string> = Object.fromEntries(
  Object.entries(patterns).map(([rank, lines]) => [rank, lines.join("")]),
);
