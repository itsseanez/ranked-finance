import { afterEach, describe, expect, it, vi } from "vitest";
import { SECTION_KEYS } from "@/features/reports/layout";
import {
  TAB_KEYS,
  parseTab,
  rememberTab,
  rememberedTab,
  sectionsOf,
  tabForHash,
  tabOf,
} from "@/features/reports/tabs";

afterEach(() => {
  vi.restoreAllMocks();
  localStorage.clear();
});

describe("report tabs", () => {
  it("sectionsOfFollowsTheSpec", () => {
    expect(sectionsOf("cash_flow")).toEqual(["cash_flow", "income_spending"]);
    expect(sectionsOf("spending")).toEqual(["spending"]);
    expect(sectionsOf("income")).toEqual(["income"]);
    expect(sectionsOf("compare")).toEqual(["compare"]);
    expect(sectionsOf("net_worth")).toEqual(["net_worth", "assets", "debt"]);
  });

  it("everySectionHasExactlyOneTab", () => {
    for (const key of SECTION_KEYS) {
      expect(sectionsOf(tabOf(key))).toContain(key);
    }
  });

  it("parseTabIgnoresUnknownValues", () => {
    expect(parseTab("spending")).toBe("spending");
    // The Sankey tab was removed before release (Dec 24, 2026); its links open the default.
    expect(parseTab("sankey")).toBeNull();
    expect(parseTab("nope")).toBeNull();
    expect(parseTab(null)).toBeNull();
    expect(parseTab("income")).toBe("income");
  });

  it("tabsAreInScreenOrder", () => {
    expect(TAB_KEYS).toEqual([
      "cash_flow",
      "spending",
      "income",
      "net_worth",
      "compare",
    ]);
  });

  it("tabForHashMapsEverySection", () => {
    expect(tabForHash("#report-section-cash_flow")).toEqual({
      tab: "cash_flow",
      section: "cash_flow",
    });
    expect(tabForHash("#report-section-debt")).toEqual({
      tab: "net_worth",
      section: "debt",
    });
    expect(tabForHash("#report-section-income")).toEqual({
      tab: "income",
      section: "income",
    });
    expect(tabForHash("#elsewhere")).toBeNull();
    expect(tabForHash("")).toBeNull();
  });

  it("rememberedTabFallsBackWithoutStorage", () => {
    rememberTab("spending");
    expect(rememberedTab()).toBe("spending");
    localStorage.setItem("reports-tab", "nope");
    expect(rememberedTab()).toBeNull();

    vi.spyOn(Storage.prototype, "getItem").mockImplementation(() => {
      throw new Error("denied");
    });
    vi.spyOn(Storage.prototype, "setItem").mockImplementation(() => {
      throw new Error("denied");
    });
    expect(() => rememberTab("spending")).not.toThrow();
    expect(rememberedTab()).toBeNull();
  });
});
