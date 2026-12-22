import { useEffect, useState, useSyncExternalStore } from "react";

/** What the user picked. "system" follows the OS setting, and keeps following it. */
export type ThemeChoice = "light" | "dark" | "system";

/** The same key and logic as public/theme.js, which applies the theme before the first paint. */
const STORAGE_KEY = "theme";
const DARK_QUERY = "(prefers-color-scheme: dark)";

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

function subscribeToTheme(onChange: () => void) {
  const observer = new MutationObserver(onChange);
  observer.observe(document.documentElement, {
    attributes: true,
    attributeFilter: ["data-theme"],
  });
  return () => observer.disconnect();
}

/**
 * The theme on screen right now, for colors computed in code (a heatmap cell's shade and the text
 * color that contrasts with it). Follows every change of data-theme on <html>.
 */
export function useAppliedTheme(): "light" | "dark" {
  return useSyncExternalStore(subscribeToTheme, () =>
    document.documentElement.dataset.theme === "dark" ? "dark" : "light",
  );
}
