import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import {
  applyAccent,
  applyChoice,
  followRank,
  readAccent,
  readChoice,
  saveAccent,
  saveChoice,
  watchSystemTheme,
} from "@/lib/theme";
// oxlint-disable-next-line no-restricted-imports -- a static file outside src, which @/ can't reach
import themeScript from "../../public/theme.js?raw";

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
  it("goldIsTheDefaultAndNeedsNoAttribute", () => {
    expect(readAccent()).toBe("gold");
    applyAccent("purple");
    expect(document.documentElement.dataset.accent).toBe("purple");
    applyAccent("gold");
    expect(document.documentElement.dataset.accent).toBeUndefined();
  });

  it("aSavedAccentIsReadBackAndAnUnknownOneMeansGold", () => {
    saveAccent("blue");
    expect(readAccent()).toBe("blue");
    saveAccent("gold");
    expect(localStorage.getItem("accent")).toBeNull();
    localStorage.setItem("accent", "plaid");
    expect(readAccent()).toBe("gold");
  });

  it("blockedStorageMeansGold", () => {
    vi.spyOn(Storage.prototype, "getItem").mockImplementation(() => {
      throw new Error("blocked");
    });
    vi.spyOn(Storage.prototype, "setItem").mockImplementation(() => {
      throw new Error("blocked");
    });
    expect(readAccent()).toBe("gold");
    expect(() => saveAccent("blue")).not.toThrow();
  });

  it("rankTakesTheHouseholdsRankAndChangesWithIt", () => {
    const root = document.documentElement;
    followRank("silver");
    expect(root.dataset.accent).toBeUndefined();

    applyAccent("rank");
    expect(root.dataset.accent).toBe("rank-silver");
    followRank("gold");
    expect(root.dataset.accent).toBe("rank-gold");
    followRank(null);
    expect(root.dataset.accent).toBe("rank-iron");
  });

  it("aRankChangeLeavesTheOtherThemesAlone", () => {
    applyAccent("purple");
    followRank("master");
    expect(document.documentElement.dataset.accent).toBe("purple");
  });

  it("theFirstPaintUsesTheRankLastSeen", () => {
    saveAccent("rank");
    followRank("diamond");
    systemPrefersDark(false);
    // The script index.html runs before anything paints.
    // oxlint-disable-next-line no-implied-eval, no-new-func -- runs our own static file
    new Function(themeScript)();
    expect(document.documentElement.dataset.accent).toBe("rank-diamond");
  });

  it("theRemovedColorWheelsChoiceMeansGold", () => {
    localStorage.setItem("accent", "custom");
    expect(readAccent()).toBe("gold");
  });
});
