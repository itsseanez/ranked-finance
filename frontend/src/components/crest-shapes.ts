/**
 * The parts of a rank's crest, in a 120 by 120 box centered on x = 60. Every rank wears the same
 * shield, and each one adds a part to the rank below it, so the outline alone shows how far up the
 * ladder it is.
 */
type Point = [number, number];
type Shape = Point[];

/** A flat part and its shade: the left side faces the light, and lower parts sit in the shade. */
type Tone = "light" | "base" | "deep";
export type Part = { d: string; tone: Tone };

/** The shape as a path with its corners softened, like the app's cards. */
function rounded(shape: Shape, radius: number): string {
  const toward = ([x, y]: Point, [tx, ty]: Point) => {
    const length = Math.hypot(tx - x, ty - y);
    const t = Math.min(radius, length / 2) / length;
    return `${(x + (tx - x) * t).toFixed(2)} ${(y + (ty - y) * t).toFixed(2)}`;
  };
  const corners = shape.map((corner, i) => {
    const before = shape[(i + shape.length - 1) % shape.length];
    const after = shape[(i + 1) % shape.length];
    return `${toward(corner, before)}Q${corner.join(" ")} ${toward(corner, after)}`;
  });
  return `M${corners.join("L")}Z`;
}
const mirror = (shape: Shape): Shape =>
  shape.map(([x, y]): Point => [120 - x, y]);

/** A part on the right and its mirror image on the left. */
const pair = (shape: Shape, left: Tone, right: Tone, radius = 2.5): Part[] => [
  { d: rounded(mirror(shape), radius), tone: left },
  { d: rounded(shape, radius), tone: right },
];

/** The shield and the enamel set into it. */
export const shield = rounded(
  [
    [60, 8],
    [91, 16],
    [91, 54],
    [60, 91],
    [29, 54],
    [29, 16],
  ],
  5,
);
export const enamel = rounded(
  [
    [60, 15],
    [84.5, 21.4],
    [84.5, 51.6],
    [60, 81],
    [35.5, 51.6],
    [35.5, 21.4],
  ],
  3.5,
);

const guards = pair(
  [
    [95, 21],
    [103, 26],
    [103, 44],
    [95, 50],
  ],
  "light",
  "base",
);
const wing = (shape: Shape) => pair(shape, "light", "base");
const wings = [
  wing([
    [84, 21],
    [118, 9],
    [110, 23],
    [84, 32],
  ]),
  wing([
    [84, 36],
    [114, 25.5],
    [106, 39],
    [84, 46.5],
  ]),
  wing([
    [84, 50.5],
    [109, 42],
    [101, 54.5],
    [82, 61],
  ]),
].map(([left, right]) => [left, right]);
/** Legend's own fourth pair, above the others. */
const highWing = wing([
  [80, 18],
  [113, -5],
  [113, 6.5],
  [84, 17],
]);
const armor = pair(
  [
    [91, 61],
    [101, 58],
    [98, 70],
    [62, 107],
    [62, 95.5],
  ],
  "base",
  "deep",
);
const outerArmor = pair(
  [
    [102, 72],
    [115, 64],
    [109, 81],
    [74, 111],
    [74, 100.5],
  ],
  "light",
  "base",
);
const spikes = pair(
  [
    [72, 14],
    [83, -2],
    [88, 17],
  ],
  "light",
  "base",
  2,
);

/** A part on the center line, drawn in two halves so it folds like the shield does. */
const middlePiece = (shape: Shape, radius = 2) => rounded(shape, radius);
const spike = middlePiece([
  [60, -7],
  [68.5, 14],
  [51.5, 14],
]);
const peak = middlePiece([
  [60, -1],
  [67, 8],
  [60, 17],
  [53, 8],
]);
const jewel = middlePiece([
  [60, -8],
  [69, 5],
  [60, 18],
  [51, 5],
]);

/** The pairs behind the shield, back to front; `crown` is behind it too, and `gem` on top. */
export type Crest = { pairs: Part[]; crown?: string; gem?: string };
export const crests: Record<string, Crest> = {
  iron: { pairs: [] },
  bronze: { pairs: guards },
  silver: { pairs: guards, gem: peak },
  gold: { pairs: wings.slice(0, 2).flat(), gem: peak },
  platinum: { pairs: wings.flat(), gem: peak },
  diamond: { pairs: [...wings.flat(), ...armor], gem: peak },
  master: { pairs: [...spikes, ...wings.flat(), ...armor], crown: spike },
  grandmaster: {
    pairs: [...spikes, ...wings.flat(), ...outerArmor, ...armor],
    crown: spike,
  },
  legend: {
    pairs: [...spikes, ...highWing, ...wings.flat(), ...outerArmor, ...armor],
    gem: jewel,
  },
};
