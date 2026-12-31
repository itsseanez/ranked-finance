import { describe, expect, it } from "vitest";
import { TAG_COLORS, sameTagName, tagDot, tagReportPath } from "@/lib/tags";

describe("tags", () => {
  // The same list as TagPaletteTest on the backend. Change both together.
  it("thePaletteMatchesTheServers", () => {
    expect(TAG_COLORS.map((c) => c.key)).toEqual([
      "slate",
      "gold",
      "emerald",
      "teal",
      "sky",
      "blue",
      "indigo",
      "violet",
      "pink",
      "rose",
      "orange",
      "amber",
    ]);
  });

  it("everyColorHasItsOwnNameAndToken", () => {
    expect(new Set(TAG_COLORS.map((c) => c.name)).size).toBe(TAG_COLORS.length);
    for (const { key, dot } of TAG_COLORS) expect(dot).toBe(`bg-tag-${key}`);
  });

  it("anUnknownColorFallsBack", () => {
    expect(tagDot("teal")).toBe("bg-tag-teal");
    expect(tagDot("plaid")).toBe("bg-tag-slate");
    expect(tagDot(undefined)).toBe("bg-tag-slate");
  });

  it("namesMatchWhateverTheirCase", () => {
    expect(sameTagName("Trip", " trip ")).toBe(true);
    expect(sameTagName("Trip", "Trips")).toBe(false);
    expect(tagReportPath("a b")).toBe("/reports/tags/a%20b");
  });
});
