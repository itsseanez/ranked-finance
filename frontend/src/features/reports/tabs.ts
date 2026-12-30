import { isSectionKey, type SectionKey } from "@/features/reports/layout";
import { reportSectionId } from "@/lib/peers";

/**
 * The Reports tabs, as the URL (`?tab=`) and saved reports name them. Tab keys, not section
 * keys: the `cash_flow` tab shows the `cash_flow` section (the flow diagram, "Where your money
 * went") and then `income_spending`. There was a Sankey tab until Dec 24, 2026, removed before
 * release.
 */
export type TabKey =
  "cash_flow" | "spending" | "income" | "net_worth" | "compare";

/** Screen order. */
export const TAB_KEYS: TabKey[] = [
  "cash_flow",
  "spending",
  "income",
  "net_worth",
  "compare",
];

export const DEFAULT_TAB: TabKey = "cash_flow";

const SECTIONS: Record<TabKey, SectionKey[]> = {
  cash_flow: ["cash_flow", "income_spending"],
  spending: ["spending"],
  income: ["income"],
  // Debt and Assets compare balances, so they sit under the net worth chart (Dec 24, 2026).
  net_worth: ["net_worth", "assets", "debt"],
  compare: ["compare"],
};

/** The sections a tab shows, top to bottom. */
export const sectionsOf = (tab: TabKey): SectionKey[] => SECTIONS[tab];

/** The tab that holds a section. */
export function tabOf(section: SectionKey): TabKey {
  return TAB_KEYS.find((tab) => SECTIONS[tab].includes(section)) ?? DEFAULT_TAB;
}

/** A tab key from the URL or a saved setup; anything unknown is null. */
export function parseTab(value: string | null | undefined): TabKey | null {
  return TAB_KEYS.find((tab) => tab === value) ?? null;
}

/**
 * The tab and section an old-style link points at (`#report-section-debt`, from Home or a
 * bookmark), or null when the hash isn't a section.
 */
export function tabForHash(
  hash: string,
): { tab: TabKey; section: SectionKey } | null {
  const prefix = `#${reportSectionId("")}`;
  if (!hash.startsWith(prefix)) return null;
  const section = hash.slice(prefix.length);
  return isSectionKey(section) ? { tab: tabOf(section), section } : null;
}

/** Element ids for one set of tabs from a `useId()` base, so the tablist and panel can sit apart. */
export const tabIdsOf = (base: string) => ({
  tab: (key: TabKey) => `${base}-tab-${key}`,
  panel: `${base}-panel`,
});

export type TabIds = ReturnType<typeof tabIdsOf>;

const STORAGE_KEY = "reports-tab";

/** The tab this browser last showed; null when none, unknown, or storage is refused. */
export function rememberedTab(): TabKey | null {
  try {
    return parseTab(localStorage.getItem(STORAGE_KEY));
  } catch {
    return null;
  }
}

/** Remembers the tab in this browser only; a refused storage is ignored. */
export function rememberTab(tab: TabKey): void {
  try {
    localStorage.setItem(STORAGE_KEY, tab);
  } catch {
    // Private mode or blocked storage: the page still works, it just won't remember.
  }
}
