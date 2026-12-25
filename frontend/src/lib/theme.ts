import { useEffect, useState } from "react";

/** What the user picked. "system" follows the OS setting, and keeps following it. */
export type ThemeChoice = "light" | "dark" | "system";

/** The same key and logic as public/theme.js, which applies the theme before the first paint. */
const STORAGE_KEY = "theme";
const DARK_QUERY = "(prefers-color-scheme: dark)";

/** The app's accent color. Gold (Legend's) is the default; the others are ranks' colors too. */
export const ACCENTS = ["gold", "purple", "blue", "teal", "rose"] as const;
export type Accent = (typeof ACCENTS)[number];
const ACCENT_KEY = "accent";

/** The saved accent; nothing saved, an unknown value, or blocked storage means gold. */
export function readAccent(): Accent {
  try {
    const saved = window.localStorage.getItem(ACCENT_KEY);
    return ACCENTS.find((accent) => accent === saved) ?? "gold";
  } catch {
    return "gold";
  }
}

/** Remembers the accent in this browser, like the theme. */
export function saveAccent(accent: Accent) {
  try {
    if (accent === "gold") window.localStorage.removeItem(ACCENT_KEY);
    else window.localStorage.setItem(ACCENT_KEY, accent);
  } catch {
    // Blocked storage: it still applies for this visit.
  }
}

/** Sets data-accent on <html>, which swaps the accent tokens in theme.css. Gold has none. */
export function applyAccent(accent: Accent) {
  if (accent === "gold") delete document.documentElement.dataset.accent;
  else document.documentElement.dataset.accent = accent;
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

/** The current accent and a setter that applies and saves it. */
export function useAccent(): [Accent, (accent: Accent) => void] {
  const [accent, setAccent] = useState<Accent>(readAccent);
  const choose = (next: Accent) => {
    saveAccent(next);
    applyAccent(next);
    setAccent(next);
  };
  return [accent, choose];
}
