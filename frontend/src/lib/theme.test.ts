import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import {
  applyChoice,
  readChoice,
  saveChoice,
  type Accent,
  watchSystemTheme,
} from "@/lib/theme";
// oxlint-disable-next-line no-restricted-imports -- a static file outside src, which @/ can't reach
import themeScript from "../../public/theme.js?raw";
import themeCss from "@/styles/theme.css?raw";

function systemPrefersDark(dark: boolean) {
  vi.stubGlobal("matchMedia", (query: string) => ({
    matches: query.includes("dark") ? dark : false,
    addEventListener: () => {},
    removeEventListener: () => {},
  }));
}

beforeEach(() => {
  localStorage.clear();
  delete document.documentElement.dataset.theme;
  delete document.documentElement.dataset.accent;
});

afterEach(() => {
  vi.unstubAllGlobals();
  vi.restoreAllMocks();
});

describe("theme", () => {
  it("systemFollowsTheMediaQuery", () => {
    systemPrefersDark(true);
    applyChoice("system");
    expect(document.documentElement.dataset.theme).toBe("dark");

    systemPrefersDark(false);
    applyChoice("system");
    expect(document.documentElement.dataset.theme).toBe("light");
  });

  it("anExplicitChoiceOverridesTheSystem", () => {
    systemPrefersDark(true);
    applyChoice("light");
    expect(document.documentElement.dataset.theme).toBe("light");

    systemPrefersDark(false);
    applyChoice("dark");
    expect(document.documentElement.dataset.theme).toBe("dark");
  });

  it("aSavedChoiceIsReadBack", () => {
    saveChoice("dark");
    expect(readChoice()).toBe("dark");
  });

  it("nothingSavedOrAnUnknownValueMeansSystem", () => {
    expect(readChoice()).toBe("system");
    localStorage.setItem("theme", "sepia");
    expect(readChoice()).toBe("system");
  });

  it("blockedStorageMeansSystem", () => {
    vi.spyOn(Storage.prototype, "getItem").mockImplementation(() => {
      throw new Error("blocked");
    });
    vi.spyOn(Storage.prototype, "setItem").mockImplementation(() => {
      throw new Error("blocked");
    });
    expect(readChoice()).toBe("system");
    expect(() => saveChoice("dark")).not.toThrow();
  });

  it("matchSystemFollowsTheOsWithNoToggleOnScreen", () => {
    let dark = false;
    let onChange: () => void = () => {};
    vi.stubGlobal("matchMedia", () => ({
      get matches() {
        return dark;
      },
      addEventListener: (_: string, listener: () => void) => {
        onChange = listener;
      },
      removeEventListener: () => {},
    }));
    const stop = watchSystemTheme();
    expect(document.documentElement.dataset.theme).toBe("light");

    dark = true;
    onChange();
    expect(document.documentElement.dataset.theme).toBe("dark");

    saveChoice("light");
    onChange();
    expect(document.documentElement.dataset.theme).toBe("light");
    stop();
  });
});

describe("accent", () => {
  const root = document.documentElement;
  // A fresh copy per test: theme.ts remembers the pick and the rank for when storage is blocked.
  let theme: typeof import("@/lib/theme");
  beforeEach(async () => {
    vi.resetModules();
    theme = await import("@/lib/theme");
    systemPrefersDark(false);
  });

  /** What the picker does. */
  function pick(accent: Accent) {
    theme.saveAccent(accent);
    theme.applyAccent(accent);
  }
  /** The script index.html runs before anything paints. */
  function firstPaint() {
    delete root.dataset.accent;
    // oxlint-disable-next-line no-implied-eval, no-new-func -- runs our own static file
    new Function(themeScript)();
  }
  function blockStorage() {
    for (const method of ["getItem", "setItem"] as const)
      vi.spyOn(Storage.prototype, method).mockImplementation(() => {
        throw new Error("blocked");
      });
  }

  it("yourRankIsTheDefaultAndStaysGoldUntilARankIsSeen", () => {
    expect(theme.readAccent()).toBe("rank");
    firstPaint();
    expect(root.dataset.accent).toBeUndefined();
    theme.applyAccent("rank");
    expect(root.dataset.accent).toBeUndefined();

    theme.followRank("silver", ["silver"]);
    expect(root.dataset.accent).toBe("rank-silver");
  });

  it("anUnlockedRanksColorIsKeptAcrossReloadsAndRankChanges", () => {
    theme.followRank("silver", ["iron", "bronze", "silver"]);
    pick("rank-bronze");
    expect(root.dataset.accent).toBe("rank-bronze");
    theme.followRank("gold", ["iron", "bronze", "silver", "gold"]);
    expect(theme.readAccent()).toBe("rank-bronze");
    firstPaint();
    expect(root.dataset.accent).toBe("rank-bronze");
  });

  it("aColorWhoseRankIsNotUnlockedGoesBackToYourRank", () => {
    pick("rank-legend");
    theme.followRank("silver", ["iron", "bronze", "silver"]);
    expect(theme.readAccent()).toBe("rank");
    expect(root.dataset.accent).toBe("rank-silver");
  });

  it("theOldGoldThemeMeansYourRank", () => {
    theme.followRank("silver", ["silver"]);
    localStorage.setItem("accent", "gold");
    expect(theme.readAccent()).toBe("rank");
    firstPaint();
    expect(root.dataset.accent).toBe("rank-silver");
  });

  it("aSavedAccentIsReadBackAndPainted", () => {
    pick("blue");
    expect(theme.readAccent()).toBe("blue");
    firstPaint();
    expect(root.dataset.accent).toBe("blue");
  });

  it("anUnknownOrRemovedAccentMeansYourRank", () => {
    theme.followRank("diamond", ["diamond"]);
    localStorage.setItem("accent", "custom");
    expect(theme.readAccent()).toBe("rank");
    firstPaint();
    expect(root.dataset.accent).toBe("rank-diamond");
  });

  it("blockedStorageStillFollowsTheRankForThisVisit", () => {
    blockStorage();
    expect(theme.readAccent()).toBe("rank");
    theme.followRank("gold", ["gold"]);
    expect(root.dataset.accent).toBe("rank-gold");
  });

  it("blockedStorageKeepsAPickForThisVisit", () => {
    blockStorage();
    pick("blue");
    theme.followRank("silver", ["silver"]);
    expect(theme.readAccent()).toBe("blue");
    expect(root.dataset.accent).toBe("blue");
  });

  it("yourRankChangesWithTheRankAndIsIronWithoutOne", () => {
    theme.followRank("silver", ["silver"]);
    theme.followRank("gold", ["gold"]);
    expect(root.dataset.accent).toBe("rank-gold");
    theme.followRank(null, []);
    expect(root.dataset.accent).toBe("rank-iron");
  });

  it("aRankChangeLeavesTheOtherThemesAlone", () => {
    pick("purple");
    theme.followRank("master", ["master"]);
    expect(root.dataset.accent).toBe("purple");
  });

  it("theFirstPaintUsesTheRankLastSeen", () => {
    theme.followRank("diamond", ["diamond"]);
    firstPaint();
    expect(root.dataset.accent).toBe("rank-diamond");
  });
});

describe("print", () => {
  const print = themeCss.slice(themeCss.indexOf("@media print"));
  const rule = (selector: string) =>
    print.slice(print.indexOf(`${selector} {`)).split("}")[0];

  it("darkModePrintsOnWhite", () => {
    expect(rule(':root[data-theme="dark"]')).toMatch(
      /color-scheme: light;[\s\S]*--color-page: #ffffff;/,
    );
  });

  it("aRecapSectionStaysWholeAndTheYearsChartsStartAPage", () => {
    expect(rule("[data-recap-section]")).toContain("break-inside: avoid");
    expect(rule("[data-recap-break]")).toContain("break-before: page");
  });
});
