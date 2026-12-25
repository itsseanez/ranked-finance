import { describe, expect, it } from "vitest";
import { rankOrder } from "@/lib/ranks";
import css from "@/styles/theme.css?raw";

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
