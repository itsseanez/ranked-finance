/**
 * Whose accounts a view covers (Reports and Home): the household's shared accounts, or Just me (the
 * accounts the viewer owns: their private ones plus the shared ones they own). The API's `scope`.
 */
export type ViewScope = "household" | "me";
const SCOPES: ViewScope[] = ["household", "me"];

/** A stored or written scope as one this app knows; anything else is null. */
export const scopeOf = (value: string | null | undefined): ViewScope | null =>
  SCOPES.find((s) => s === value) ?? null;

/**
 * The scope last picked on a page in this browser, under that page's storage key (Household when
 * none, or when storage is unavailable).
 */
export function rememberedScope(storageKey: string): ViewScope {
  try {
    return scopeOf(window.localStorage.getItem(storageKey)) ?? "household";
  } catch {
    return "household";
  }
}

/** Remembers the scope for the next visit; a browser that refuses storage just doesn't remember. */
export function rememberScope(storageKey: string, scope: ViewScope) {
  try {
    window.localStorage.setItem(storageKey, scope);
  } catch {
    // Private windows and blocked storage: the URL still carries it for this visit.
  }
}
