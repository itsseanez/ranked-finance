import { useEffect, useState } from "react";
import { rankOrder } from "@/lib/ranks";

/** What the user picked. "system" follows the OS setting, and keeps following it. */
export type ThemeChoice = "light" | "dark" | "system";

/** The same key and logic as public/theme.js, which applies the theme before the first paint. */
const STORAGE_KEY = "theme";
const DARK_QUERY = "(prefers-color-scheme: dark)";

/**
 * The app's color themes. Gold (Legend's) is the default; mono, purple, blue, and rose are whole
 * palettes in theme.css; "rank" is the household's rank's own palette, and changes with the rank.
 */
export const ACCENTS = [
  "gold",
  "mono",
  "purple",
  "blue",
  "rose",
  "rank",
] as const;
export type Accent = (typeof ACCENTS)[number];
const ACCENT_KEY = "accent";
/** The rank last seen here, so public/theme.js can paint its colors before the rank loads. */
const RANK_KEY = "accent-rank";
/** The rank last seen, for when storage is blocked. */
let seenRank: string | null = null;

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

/** The rank whose colors "rank" uses; Iron's before there is one, as on the profile picture's ring. */
function readRank(): string {
  let saved = seenRank;
  try {
    saved ??= window.localStorage.getItem(RANK_KEY);
  } catch {
    // Blocked storage: Iron until the rank loads.
  }
  return rankOrder.find((rank) => rank === saved) ?? "iron";
}

/** Sets data-accent on <html>, which swaps the tokens in theme.css. Gold has none. */
export function applyAccent(accent: Accent) {
  const root = document.documentElement;
  if (accent === "gold") delete root.dataset.accent;
  else root.dataset.accent = accent === "rank" ? `rank-${readRank()}` : accent;
}

/** Remembers the household's rank and, when the theme follows it, changes the colors with it. */
export function followRank(rank: string | null) {
  seenRank = rank ?? "iron";
  try {
    window.localStorage.setItem(RANK_KEY, seenRank);
  } catch {
    // Blocked storage: remembered for this visit only.
  }
  // Not applyAccent for every accent: with blocked storage, readAccent can't see the one in use.
  if (document.documentElement.dataset.accent?.startsWith("rank-"))
    applyAccent("rank");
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
