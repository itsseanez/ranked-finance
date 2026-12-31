import { describe, expect, it } from "vitest";
import { rankOrder } from "@/lib/ranks";
import { TAG_COLORS } from "@/lib/tags";
import css from "@/styles/theme.css?raw";
import { colorDistance } from "@/test/contrast";

/** WCAG relative luminance. */
function luminance(hex: string): number {
  const [r, g, b] = [1, 3, 5].map((i) => {
    const c = parseInt(hex.slice(i, i + 2), 16) / 255;
    return c <= 0.04045 ? c / 12.92 : ((c + 0.055) / 1.055) ** 2.4;
  });
  return 0.2126 * r + 0.7152 * g + 0.0722 * b;
}

/** The WCAG contrast ratio between two colors, 1 to 21. */
function contrast(a: string, b: string): number {
  const [x, y] = [luminance(a), luminance(b)];
  return (Math.max(x, y) + 0.05) / (Math.min(x, y) + 0.05);
}

/** The --color-* tokens in the first block that opens with `selector`. */
function block(selector: string): Record<string, string> {
  const start = css.indexOf(`${selector} {`);
  expect(start, selector).toBeGreaterThan(-1);
  const body = css.slice(start, css.indexOf("\n  }", start));
  return Object.fromEntries(
    [...body.matchAll(/--color-([\w-]+):\s*(#[0-9a-f]{6});/g)].map(
      ([, name, value]) => [name, value],
    ),
  );
}

const root = (() => {
  const body = css.slice(css.indexOf("@theme {"), css.indexOf("--font-sans"));
  return Object.fromEntries(
    [...body.matchAll(/--color-([\w-]+):\s*(#[0-9a-f]{6});/g)].map(
      ([, name, value]) => [name, value],
    ),
  );
})();
const rootDark = (() => {
  const start = css.indexOf(':root[data-theme="dark"] {');
  const body = css.slice(start, css.indexOf("\n}", start));
  return Object.fromEntries(
    [...body.matchAll(/--color-([\w-]+):\s*(#[0-9a-f]{6});/g)].map(
      ([, name, value]) => [name, value],
    ),
  );
})();

// The cascade: the dark base, then a theme's light block, then its dark block.
const themes = [
  ["gold light", root],
  ["gold dark", { ...root, ...rootDark }],
  ...[
    "mono",
    "purple",
    "blue",
    "rose",
    // Legend's is the default theme.
    ...rankOrder.filter((r) => r !== "legend").map((r) => `rank-${r}`),
  ].flatMap((name) => {
    const light = block(`:root[data-accent="${name}"]`);
    const dark = block(`:root[data-theme="dark"][data-accent="${name}"]`);
    return [
      [`${name} light`, { ...root, ...light }],
      [`${name} dark`, { ...root, ...rootDark, ...light, ...dark }],
    ] as const;
  }),
] as [string, Record<string, string>][];

describe("every provided theme meets WCAG AA", () => {
  it.each(themes)("%s", (name, t) => {
    const text: [string, string][] = [
      ["ink", "page"],
      ["ink", "card"],
      ["ink", "accent-tint"],
      ["accent", "page"],
      ["accent", "card"],
      ["accent", "accent-tint"],
      ["accent-dark", "card"],
      ["on-accent", "accent-fill"],
      ["gain", "card"],
      ["gain-strong", "accent-tint"],
      ["debt", "card"],
      ["warn", "card"],
    ];
    // Rank themes leave the banners in each rank's own colors.
    if (!name.startsWith("rank-")) {
      expect(contrast("#0a0a0a", t["banner-light"])).toBeGreaterThanOrEqual(12);
      expect(contrast("#ffffff", t["banner-dark"])).toBeGreaterThanOrEqual(9);
      text.push(["on-accent-detail", "banner-dark"]);
      text.push(["on-accent-detail", "accent-deep"]);
    }
    for (const [on, under] of text)
      expect(
        contrast(t[on], t[under]),
        `${on} on ${under}`,
      ).toBeGreaterThanOrEqual(4.5);
    expect(
      contrast(t["accent-line"], t.card),
      "accent-line on card",
    ).toBeGreaterThanOrEqual(3);
  });
});

/** `color` at `alpha` over `under`, as a tint or faded text lands on a surface. */
function over(color: string, alpha: number, under: string): string {
  const mixed = [1, 3, 5].map((i) => {
    const [top, bottom] = [color, under].map((hex) =>
      parseInt(hex.slice(i, i + 2), 16),
    );
    return Math.round(top * alpha + bottom * (1 - alpha));
  });
  return `#${mixed.map((c) => c.toString(16).padStart(2, "0")).join("")}`;
}

// Goal cards, the goal dialog, and Gold's two targets fade their text and tint their surfaces.
describe("plan pills and panels meet WCAG AA", () => {
  it.each(themes)("%s", (_, t) => {
    const warnWash = over(t.warn, 0.05, t.card);
    const faded: [string, number, string, string][] = [];
    // A goal's card is the accent tint while it's the step you're on.
    for (const under of ["card", "accent-tint"]) {
      const surface = t[under];
      faded.push(
        ["ink", 0.75, over(t.ink, 0.03, surface), `quiet pill on ${under}`],
        ["ink", 0.7, over(t.ink, 0.03, surface), `status pill on ${under}`],
        ["ink", 0.7, over(t.ink, 0.02, surface), `panel text on ${under}`],
        ["ink", 0.7, surface, `quiet text on ${under}`],
        ["gain-strong", 1, over(t.gain, 0.08, surface), `gain on ${under}`],
      );
    }
    faded.push(
      ["ink", 0.8, t.card, "preset tile"],
      ["ink", 0.7, warnWash, "quiet text on the warning"],
      ["ink", 0.8, warnWash, "text on the warning"],
      ["warn", 1, warnWash, "warn on the warning"],
      ["accent", 1, over(t.ink, 0.02, t.card), "accent on a panel"],
    );
    for (const [color, alpha, surface, what] of faded)
      expect(
        contrast(over(t[color], alpha, surface), surface),
        what,
      ).toBeGreaterThanOrEqual(4.5);
    // The picked preset's border, and the arrow between before and after.
    expect(contrast(t.accent, t.card), "tile border").toBeGreaterThanOrEqual(3);
    for (const surface of [t["accent-tint"], warnWash])
      expect(
        contrast(over(t.ink, 0.6, surface), surface),
        "arrow",
      ).toBeGreaterThanOrEqual(3);
  });
});

// The donut sorts by size, so any two groups can touch. These are usually among its slices.
const largest = [
  "housing",
  "food",
  "transport",
  "shopping",
  "utilities",
  "insurance",
  "health",
  "debt",
];
const categoryGroups = [
  ...largest,
  "entertainment",
  "travel",
  "family",
  "personal",
  "giving",
  "gov",
  "services",
  "cash",
  "other",
];
const pairs = (names: string[]) =>
  names.flatMap((a, i) => names.slice(i + 1).map((b) => [a, b]));
/** The worse of the two common kinds of color blindness. */
const colorBlindDistance = (a: string, b: string) =>
  Math.min(colorDistance(a, b, "protan"), colorDistance(a, b, "deutan"));

describe("category chart colors", () => {
  it.each(themes)("stand out on the card: %s", (_, t) => {
    for (const name of [...categoryGroups, "income", "transfer"])
      expect(
        contrast(t[`cat-${name}`], t.card),
        `${name} on card`,
      ).toBeGreaterThanOrEqual(3);
  });

  it.each([
    ["light", root],
    ["dark", { ...root, ...rootDark }],
  ] as [string, Record<string, string>][])("differ: %s", (_, t) => {
    const color = (name: string) => t[`cat-${name}`];
    for (const [a, b] of pairs(largest)) {
      const pair = `${a} and ${b}`;
      expect(colorDistance(color(a), color(b)), pair).toBeGreaterThan(15);
      expect(colorBlindDistance(color(a), color(b)), pair).toBeGreaterThan(8);
    }
    // Every group can't be that far from every other, so rare ones only have to look different.
    for (const [a, b] of pairs(categoryGroups)) {
      const pair = `${a} and ${b}`;
      expect(colorDistance(color(a), color(b)), pair).toBeGreaterThan(7.5);
    }
    // Invested flows out beside the spending groups.
    for (const name of largest)
      expect(
        colorDistance(color("transfer"), color(name)),
        `invested and ${name}`,
      ).toBeGreaterThan(14);
  });

  it("print in the light colors", () => {
    const print = css.slice(css.indexOf("@media print"));
    for (const name of [...categoryGroups, "income", "transfer"])
      expect(print).toContain(`--color-cat-${name}: ${root[`cat-${name}`]};`);
  });
});

describe("tag colors", () => {
  it.each(themes)("each dot stands out on the card: %s", (_, t) => {
    for (const { key } of TAG_COLORS)
      expect(
        contrast(t[`tag-${key}`], t.card),
        `${key} on card`,
      ).toBeGreaterThanOrEqual(3);
  });

  it("print in the light colors", () => {
    const print = css.slice(css.indexOf("@media print"));
    for (const { key } of TAG_COLORS)
      expect(print).toContain(`--color-tag-${key}: ${root[`tag-${key}`]};`);
  });
});
