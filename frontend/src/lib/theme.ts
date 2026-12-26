import { useEffect, useState } from "react";
import { rankOrder } from "@/lib/ranks";

/** What the user picked. "system" follows the OS setting, and keeps following it. */
export type ThemeChoice = "light" | "dark" | "system";

/** The same key and logic as public/theme.js, which applies the theme before the first paint. */
const STORAGE_KEY = "theme";
const DARK_QUERY = "(prefers-color-scheme: dark)";

/**
 * The app's color themes. "rank", the default, is the household's rank's own palette, and changes
 * with the rank; mono, purple, blue, and rose are whole palettes in theme.css.
 */
export const ACCENTS = ["rank", "mono", "purple", "blue", "rose"] as const;
type RankName = (typeof rankOrder)[number];
/** One rank's palette, kept whatever the rank is now. Offered once that rank is unlocked. */
export type RankTheme = `rank-${RankName}`;
export type Accent = (typeof ACCENTS)[number] | RankTheme;
const themes: readonly Accent[] = [
  ...ACCENTS,
  ...rankOrder.map((rank): RankTheme => `rank-${rank}`),
];
const ACCENT_KEY = "accent";
/** The rank last seen here, so public/theme.js can paint its colors before the rank loads. */
const RANK_KEY = "accent-rank";
/** The rank last seen, for when storage is blocked. */
let seenRank: string | null = null;
/** The accent picked on this visit, for when storage is blocked. */
let pickedAccent: Accent | null = null;

/** The saved accent; nothing saved or an unknown value means the household's rank's. */
export function readAccent(): Accent {
  try {
    const saved = window.localStorage.getItem(ACCENT_KEY);
    return themes.find((accent) => accent === saved) ?? "rank";
  } catch {
    return pickedAccent ?? "rank";
  }
}

/** Remembers the accent in this browser, like the theme. */
export function saveAccent(accent: Accent) {
  pickedAccent = accent;
  try {
    window.localStorage.setItem(ACCENT_KEY, accent);
  } catch {
    // Blocked storage: it still applies for this visit.
  }
}

/** The rank whose colors "rank" uses; null until one has been seen in this browser. */
function readRank(): string | null {
  let saved = seenRank;
  try {
    saved ??= window.localStorage.getItem(RANK_KEY);
  } catch {
    // Blocked storage: unknown until the rank loads.
  }
  return rankOrder.find((rank) => rank === saved) ?? null;
}

/**
 * Sets data-accent on <html>, which swaps the tokens in theme.css. Legend's gold is the base there,
 * so "rank" sets none before a rank has been seen (sign-in, first-run setup), so those screens are gold.
 */
export function applyAccent(accent: Accent) {
  const root = document.documentElement;
  const rank = accent === "rank" ? readRank() : null;
  if (rank) root.dataset.accent = `rank-${rank}`;
  else if (accent === "rank") delete root.dataset.accent;
  else root.dataset.accent = accent;
}

/**
 * Remembers the household's rank and, when the theme follows it, changes the colors with it. A
 * household with no rank yet gets Iron's, as on the profile picture's ring. A saved rank color this
 * household hasn't unlocked goes back to following the rank.
 */
export function followRank(rank: string | null, unlocked: readonly RankName[]) {
  seenRank = rank ?? "iron";
  try {
    window.localStorage.setItem(RANK_KEY, seenRank);
  } catch {
    // Blocked storage: remembered for this visit only.
  }
  const accent = readAccent();
  if (
    accent.startsWith("rank-") &&
    !unlocked.some((name) => accent === `rank-${name}`)
  )
    saveAccent("rank");
  if (readAccent() === "rank") applyAccent("rank");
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
