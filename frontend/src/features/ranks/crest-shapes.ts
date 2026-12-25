/**
 * The metal parts of a rank's crest, in a 120 by 118 box centered on x = 60. Every rank wears the
 * same shield, and each one adds a part to the rank below it, so the outline alone shows how far
 * up the ladder it is.
 */
type Point = [number, number];
type Shape = Point[];

/** One flat face of a beveled part, and how directly it faces the light, from -1 to 1. */
type Facet = { d: string; lit: number };
export type Plate = { outline: string; face: string; facets: Facet[] };

const path = (shape: Shape) =>
  `M${shape.map(([x, y]) => `${x.toFixed(2)} ${y.toFixed(2)}`).join("L")}Z`;
const mirror = (shape: Shape): Shape =>
  shape.map(([x, y]): Point => [120 - x, y]).reverse();

/** The convex, clockwise `shape` with every edge moved `by` toward the inside. */
function inset(shape: Shape, by: number): Shape {
  const edges = shape.map(([x, y], i) => {
    const [nx, ny] = shape[(i + 1) % shape.length];
    const length = Math.hypot(nx - x, ny - y);
    const [dx, dy] = [(nx - x) / length, (ny - y) / length];
    return { x: x - dy * by, y: y + dx * by, dx, dy };
  });
  return edges.map((edge, i) => {
    const last = edges[(i + edges.length - 1) % edges.length];
    const cross = last.dx * edge.dy - last.dy * edge.dx;
    const t =
      ((edge.x - last.x) * edge.dy - (edge.y - last.y) * edge.dx) / cross;
    return [last.x + last.dx * t, last.y + last.dy * t];
  });
}

/** The faces between two outlines, shaded for light from the upper left. */
function facets(outer: Shape, inner: Shape, rising = 1): Facet[] {
  return outer.map((a, i) => {
    const next = (i + 1) % outer.length;
    const b = outer[next];
    const length = Math.hypot(b[0] - a[0], b[1] - a[1]);
    const [nx, ny] = [(b[1] - a[1]) / length, -(b[0] - a[0]) / length];
    return {
      d: path([a, b, inner[next], inner[i]]),
      lit: Number((rising * (nx * -0.45 + ny * -0.9)).toFixed(2)),
    };
  });
}

const plate = (shape: Shape, bevel = 1.8): Plate => {
  const face = inset(shape, bevel);
  return {
    outline: path(shape),
    face: path(face),
    facets: facets(shape, face),
  };
};
const pair = (shape: Shape) => [plate(shape), plate(mirror(shape))];

const shield: Shape = [
  [60, 9],
  [91, 16],
  [92, 53],
  [60, 91],
  [28, 53],
  [29, 16],
];
const band = inset(shield, 2.2);
const lip = inset(shield, 6);
const enamel = inset(shield, 7.6);
/** The shield itself: an outer bevel, a flat band, and an inner bevel down to the enamel. */
export const frame = {
  outline: path(shield),
  band: path(band),
  enamel: path(enamel),
  facets: [...facets(shield, band), ...facets(lip, enamel, -1)],
};

const guard = pair([
  [93, 21],
  [102, 26],
  [102, 45],
  [94, 51],
]);
const peak = [
  plate([
    [60, 0],
    [68, 10],
    [60, 19],
    [52, 10],
  ]),
];
const feathers = [
  pair([
    [84, 20],
    [117, 8],
    [109, 23],
    [84, 33],
  ]),
  pair([
    [85, 35],
    [113, 25.5],
    [105, 39],
    [85, 47],
  ]),
  pair([
    [85, 49],
    [109, 41.5],
    [101, 53.5],
    [84, 60],
  ]),
];
/** Legend's own fourth feather, over the others. */
const highFeather = pair([
  [80, 17],
  [112, -6],
  [112, 7.6],
  [84, 18],
]);
const skirt = pair([
  [90.5, 57],
  [101, 55],
  [99, 68],
  [61.2, 106],
  [61.2, 95],
]);
const outerSkirt = pair([
  [102, 69],
  [116, 62],
  [107, 83],
  [74, 111],
  [70, 101],
]);
const spikes = pair([
  [71, 15],
  [83, -2],
  [87, 19],
]);
const crown = [
  ...spikes,
  plate([
    [60, -7],
    [69, 14],
    [51, 14],
  ]),
];

/** Legend's crown jewel, between its spikes. */
const crownJewel = [
  plate(
    [
      [60, -8],
      [70, 7],
      [60, 21],
      [50, 7],
    ],
    3.2,
  ),
];

/** The parts behind the shield, back to front, and those on top of it. */
export type Crest = { behind: Plate[]; front: Plate[] };
export const crests: Record<string, Crest> = {
  iron: { behind: [], front: [] },
  bronze: { behind: guard, front: [] },
  silver: { behind: guard, front: peak },
  gold: { behind: feathers.slice(0, 2).flat(), front: peak },
  platinum: { behind: feathers.flat(), front: peak },
  diamond: { behind: [...feathers.flat(), ...skirt], front: peak },
  master: { behind: [...crown, ...feathers.flat(), ...skirt], front: [] },
  grandmaster: {
    behind: [...crown, ...feathers.flat(), ...outerSkirt, ...skirt],
    front: [],
  },
  legend: {
    behind: [
      ...spikes,
      ...highFeather,
      ...feathers.flat(),
      ...outerSkirt,
      ...skirt,
    ],
    front: crownJewel,
  },
};
