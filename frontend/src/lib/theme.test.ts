import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import {
  applyChoice,
  readChoice,
  saveChoice,
  watchSystemTheme,
} from "@/lib/theme";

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
