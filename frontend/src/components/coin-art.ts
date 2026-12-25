/**
 * The line art on each rank's coin, drawn once in a 100 by 100 box around 50,50. Every coin has its
 * own engraving, edge, and dial shape, taken from the insignia in its middle.
 */
export type CoinArt = {
  /** The dial's outline, as [x, y] points. */
  dial: [number, number][];
  /** The dial's enamel, when it's deeper than the rank's banner. */
  enamel?: string;
  /** The engraving on the dial. */
  engraving: string[];
  /** What fills the middle where the insignia would sit, for art shown without one. */
  middle?: string[];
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
/** `n` cuts across the rim; `lean` slants them, like rope. */
const milled = (n: number, lean = 0, from = 45.2, to = 49) =>
  steps(n)
    .map((i) => line([at(from, (turn * i) / n), at(to, (turn * i) / n + lean)]))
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
/** The stretch of the grove the insignia covers. */
const groveMiddle = steps(9).map((i) => {
  const x = 34 + i * 4;
  const joint = 34 + ((i * 11) % 30);
  return `M${x - 1.2} 30V${joint - 0.8}M${x + 1.2} 30V${joint - 0.8}M${x - 1.8} ${joint}H${x + 1.8}M${x - 1.2} ${joint + 0.8}V70M${x + 1.2} ${joint + 0.8}V70`;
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
/** Master's guard: the four-lobed outline of a tsuba. */
const guard = around((a) => 31 + 11 * Math.abs(Math.cos(2 * a)) ** 0.75, 160);
/** Grandmaster's star: two crossed squares, a commander's eight points. */
const commander = steps(16).map((i) => at(i % 2 ? 33 : 43.4, (turn * i) / 16));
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

/** Grandmaster's rivets, one in the metal between each pair of points. */
const rivets = (size: number) =>
  steps(8)
    .map((i) => dot(40.2, (turn * (i + 0.5)) / 8, size))
    .join("");

/** Legend's dial: its own shield, wide enough for the wings, reaching the bezel at each corner. */
const shield = (() => {
  // The right side from the top point down to the tip: a dipping shoulder, then one long curve.
  const curve = (
    [a, b, c, d]: [number, number][],
    n: number,
  ): [number, number][] =>
    steps(n).map((i) => {
      const t = i / n;
      const mix = (k: 0 | 1) =>
        (1 - t) ** 3 * a[k] +
        3 * (1 - t) ** 2 * t * b[k] +
        3 * (1 - t) * t ** 2 * c[k] +
        t ** 3 * d[k];
      return [mix(0), mix(1)];
    });
  const right = [
    ...curve(
      [
        [50, 9],
        [58, 16],
        [69, 19],
        [81, 20.5],
      ],
      16,
    ),
    ...curve(
      [
        [81, 20.5],
        [86, 52],
        [78, 76],
        [50, 91.5],
      ],
      40,
    ),
  ];
  const left = right
    .slice(1)
    .map(([x, y]): [number, number] => [100 - x, y])
    .reverse();
  return [...right, [50, 91.5] as [number, number], ...left];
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
/** Legend's laurels: a branch up each side of the shield, its leaves in pairs along the stem. */
const laurels = [1, -1]
  .flatMap((side) =>
    steps(8).flatMap((i) => {
      // From near the shield's tip up to its widest, following the gold between it and the bezel.
      const a = (side * turn * (157 - i * 9.5)) / 360;
      const r = 39.4 - i * 0.12;
      return [1, -1].map((out) => {
        const long = side * 0.15;
        const reach = out * (i === 7 ? 1.4 : 2.5);
        const [base, tip] = [at(r, a), at(r + reach, a - long)];
        const belly = at(r + reach * 1.25, a - long * 0.42);
        const back = at(r + reach * 0.12, a - long * 0.62);
        return `M${pt(base)}Q${pt(belly)} ${pt(tip)}Q${pt(back)} ${pt(base)}Z`;
      });
    }),
  )
  .join("");
/** Legend's bezel: polished flutes, every other face catching the light. */
const flutes = steps(60)
  .map((i) => {
    const [a, b] = [(turn * i) / 60, (turn * (i + 0.5)) / 60];
    return closed([at(44, a), at(49.4, a), at(49.4, b), at(44, b)]);
  })
  .join("");

export const coinArt: Record<string, CoinArt> = {
  iron: {
    dial: round,
    engraving: grove,
    middle: groveMiddle,
    cuts: milled(36),
  },
  bronze: {
    dial: polygon(8, 43, 0.5),
    engraving: spin,
    middle: spinMiddle,
    cuts: milled(72, 0.07, 46.2),
  },
  silver: {
    dial: round,
    engraving: blossom,
    middle: blossomMiddle,
    cuts: beads(60, 1.55),
    raised: beads(60, 1.05),
  },
  gold: { dial: round, engraving: kiku, middle: kikuMiddle, cuts: milled(120) },
  platinum: {
    dial: polygon(6, 43),
    engraving: fans,
    cuts: milled(120, 0, 46.8),
  },
  diamond: {
    dial: polygon(12, 42.5),
    engraving: facets,
    middle: facetsMiddle,
    cuts: closed(steps(96).map((i) => at(i % 2 ? 45 : 49, (turn * i) / 96))),
  },
  master: {
    dial: guard,
    engraving: cord,
    cuts: milled(80, 0.08) + milled(80, -0.08),
  },
  grandmaster: {
    dial: commander,
    enamel: "#0b1436",
    engraving: asanoha,
    cuts: milled(144, 0, 46.4) + rivets(2.5),
    raised: rivets(1.8),
  },
  legend: {
    dial: shield,
    enamel: "#0d0a06",
    engraving: rays,
    middle: raysMiddle,
    cuts: milled(120, 0, 44, 49.4) + laurels,
    raised: flutes + laurels,
  },
};

/** The dial's outline for an SVG path, and for CSS `clip-path`. */
export const dialPath = (art: CoinArt) => closed(art.dial);
export const dialClip = (art: CoinArt) =>
  `polygon(${art.dial.map(([x, y]) => `${x.toFixed(2)}% ${y.toFixed(2)}%`).join(",")})`;
