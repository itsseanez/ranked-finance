import { describe, expect, it } from "vitest";
import { contrast } from "@/lib/accent-color";
import css from "@/styles/theme.css?raw";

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
  ...["mono", "purple", "blue", "rose"].flatMap((name) => {
    const light = block(`:root[data-accent="${name}"]`);
    const dark = block(`:root[data-theme="dark"][data-accent="${name}"]`);
    return [
      [`${name} light`, { ...root, ...light }],
      [`${name} dark`, { ...root, ...rootDark, ...light, ...dark }],
    ] as const;
  }),
] as [string, Record<string, string>][];

describe("every provided theme meets WCAG AA", () => {
  it.each(themes)("%s", (_, t) => {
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
