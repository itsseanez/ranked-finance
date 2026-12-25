import { describe, expect, it } from "vitest";
import {
  accentTokens,
  contrast,
  hexToHsv,
  hsvToHex,
  parseHex,
} from "@/lib/accent-color";

const picks = [
  "#ffff66", // pale yellow: vanishes on white
  "#000033", // near-black navy: vanishes on charcoal
  "#ff0000",
  "#808080",
  "#ffffff",
  "#000000",
  "#b8913f",
];

describe("accentTokens", () => {
  it.each(picks)("%s stays readable everywhere it is used", (pick) => {
    const t = accentTokens(pick);
    // Buttons keep the exact color, with whichever of black or white reads better on it.
    expect(t.fill).toBe(pick);
    expect(contrast(t.on, t.fill)).toBeGreaterThanOrEqual(4.5);
    // Text on the highlight grey of each theme, the hardest surface it sits on.
    expect(contrast(t.light, "#f4f4f4")).toBeGreaterThanOrEqual(4.5);
    expect(contrast(t.dark, "#2e2e2e")).toBeGreaterThanOrEqual(4.5);
    // Bars and lines on each theme's cards.
    expect(contrast(t.lightLine, "#ffffff")).toBeGreaterThanOrEqual(3);
    expect(contrast(t.darkLine, "#212121")).toBeGreaterThanOrEqual(3);
  });

  it("leavesAReadableColorAlone", () => {
    expect(accentTokens("#5b3fd6").light).toBe("#5b3fd6");
    expect(accentTokens("#a797ff").dark).toBe("#a797ff");
  });
});

describe("parseHex", () => {
  it("acceptsTheUsualWaysToWriteOne", () => {
    expect(parseHex("#B8913F")).toBe("#b8913f");
    expect(parseHex(" b8913f ")).toBe("#b8913f");
    expect(parseHex("#f0a")).toBe("#ff00aa");
  });

  it("rejectsAnythingElse", () => {
    for (const bad of ["", "red", "#12345", "#12345g", "url(x)"])
      expect(parseHex(bad)).toBeNull();
  });
});

describe("hsv", () => {
  it("roundTrips", () => {
    for (const hex of picks) expect(hsvToHex(hexToHsv(hex))).toBe(hex);
  });
});
