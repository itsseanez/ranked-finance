import { useEffect, useState } from "react";
import { accentTokens, parseHex, type AccentTokens } from "@/lib/accent-color";

/** What the user picked. "system" follows the OS setting, and keeps following it. */
export type ThemeChoice = "light" | "dark" | "system";

/** The same key and logic as public/theme.js, which applies the theme before the first paint. */
const STORAGE_KEY = "theme";
const DARK_QUERY = "(prefers-color-scheme: dark)";

/**
 * The app's color themes. Gold (Legend's) is the default; mono, purple, blue, and rose are whole
 * palettes in theme.css; "custom" is any accent color from the wheel.
 */
export const ACCENTS = [
  "gold",
  "mono",
  "purple",
  "blue",
  "rose",
  "custom",
] as const;
export type Accent = (typeof ACCENTS)[number];
const ACCENT_KEY = "accent";
/** The custom color's tokens as JSON, already worked out, so public/theme.js only copies them. */
const CUSTOM_KEY = "accent-custom";
/** Where the wheel starts before anyone has picked a color. */
const FIRST_CUSTOM = "#b8913f";

/** The CSS variables theme.css reads for the custom accent. */
const customVariables: Record<keyof AccentTokens, string> = {
  fill: "--custom-fill",
  on: "--custom-on",
  light: "--custom-light",
  dark: "--custom-dark",
  lightLine: "--custom-light-line",
  darkLine: "--custom-dark-line",
};

/** The saved custom color, or null when there's none (or it isn't a color). */
function readCustom(): string | null {
  try {
    const saved: unknown = JSON.parse(
      window.localStorage.getItem(CUSTOM_KEY) ?? "null",
    );
    return saved && typeof saved === "object" && "fill" in saved
      ? parseHex(String(saved.fill))
      : null;
  } catch {
    return null;
  }
}

/** The saved accent; nothing saved, an unknown value, or blocked storage means gold. */
export function readAccent(): Accent {
  try {
    const saved = window.localStorage.getItem(ACCENT_KEY);
    if (saved === "custom" && !readCustom()) return "gold";
    return ACCENTS.find((accent) => accent === saved) ?? "gold";
  } catch {
    return "gold";
  }
}

/** Remembers the accent in this browser, like the theme. A custom one needs its color. */
export function saveAccent(accent: Accent, custom?: string) {
  try {
    if (custom)
      window.localStorage.setItem(
        CUSTOM_KEY,
        JSON.stringify(accentTokens(custom)),
      );
    if (accent === "gold") window.localStorage.removeItem(ACCENT_KEY);
    else window.localStorage.setItem(ACCENT_KEY, accent);
  } catch {
    // Blocked storage: it still applies for this visit.
  }
}

/** Sets data-accent on <html>, which swaps the accent tokens in theme.css. Gold has none. */
export function applyAccent(accent: Accent, custom?: string) {
  const root = document.documentElement;
  if (accent === "gold") delete root.dataset.accent;
  else root.dataset.accent = accent;
  if (!custom) return;
  const tokens = accentTokens(custom);
  for (const key of Object.keys(customVariables) as (keyof AccentTokens)[])
    root.style.setProperty(customVariables[key], tokens[key]);
}

/** The saved choice; nothing saved, an unknown value, or blocked storage means "system". */
export function readChoice(): ThemeChoice {
  try {
    const saved = window.localStorage.getItem(STORAGE_KEY);
    return saved === "light" || saved === "dark" ? saved : "system";
  } catch {
    return "system";
  }
}

/** Remembers the choice in this browser. Blocked storage just means it isn't remembered. */
export function saveChoice(choice: ThemeChoice) {
  try {
    if (choice === "system") window.localStorage.removeItem(STORAGE_KEY);
    else window.localStorage.setItem(STORAGE_KEY, choice);
  } catch {
    // Private windows can block storage; the theme still applies for this visit.
  }
}

/** Sets data-theme on <html> to "light" or "dark", resolving "system" from the OS. */
export function applyChoice(choice: ThemeChoice) {
  const dark =
    choice === "dark" ||
    (choice === "system" && window.matchMedia(DARK_QUERY).matches);
  document.documentElement.dataset.theme = dark ? "dark" : "light";
}

/**
 * Keeps "Match system" live for the whole app: applies the saved choice now and again whenever the
 * OS switches between light and dark. Installed once in main.tsx, so it works on every screen,
 * including sign-in and phones where no toggle is on screen. Returns the unsubscribe.
 */
export function watchSystemTheme(): () => void {
  applyChoice(readChoice());
  const media = window.matchMedia(DARK_QUERY);
  const onChange = () => applyChoice(readChoice());
  media.addEventListener("change", onChange);
  return () => media.removeEventListener("change", onChange);
}

/** The current choice and a setter that applies and saves it (watchSystemTheme follows the OS). */
export function useThemeChoice(): [ThemeChoice, (choice: ThemeChoice) => void] {
  const [choice, setChoice] = useState<ThemeChoice>(readChoice);

  useEffect(() => {
    applyChoice(choice);
  }, [choice]);

  const choose = (next: ThemeChoice) => {
    saveChoice(next);
    setChoice(next);
  };
  return [choice, choose];
}

/** The current accent, the custom color, and setters that apply and save them. */
export function useAccent() {
  const [accent, setAccent] = useState<Accent>(readAccent);
  const [custom, setCustom] = useState(() => readCustom() ?? FIRST_CUSTOM);
  const choose = (next: Accent, color = custom) => {
    const picked = next === "custom" ? color : undefined;
    saveAccent(next, picked);
    applyAccent(next, picked);
    setAccent(next);
    setCustom(color);
  };
  return {
    accent,
    custom,
    choose: (next: Accent) => choose(next),
    chooseCustom: (color: string) => choose("custom", color),
  };
}
