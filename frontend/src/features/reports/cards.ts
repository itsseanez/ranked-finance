import type { ReportSetup, SectionKey } from "@/features/reports/layout";
import { sectionId } from "@/features/reports/peer-figures";
import { TAB_KEYS, type TabKey } from "@/features/reports/tabs";
import {
  CARD_KEYS,
  reconcileCards,
  type CardPage,
  type CardState,
} from "@/lib/card-layouts";

/** The tabs with cards to move and hide. Income has one card, so it isn't customizable. */
export type CardTab = Exclude<TabKey, "income">;
export const CARD_TABS = TAB_KEYS.filter((t): t is CardTab => t !== "income");

export const cardTabOf = (tab: TabKey): CardTab | null =>
  tab === "income" ? null : tab;

export const cardPageOf = (tab: CardTab) =>
  `reports.${tab}` as const satisfies CardPage;

/** Each tab's cards. A saved report may have only some tabs, or none (saved before cards moved). */
export type ReportCards = Record<CardTab, CardState[]>;

export const reportCards = (
  of: (tab: CardTab) => CardState[],
): ReportCards => ({
  cash_flow: of("cash_flow"),
  spending: of("spending"),
  net_worth: of("net_worth"),
  compare: of("compare"),
});

/** The tabs a stored setup has cards for, matched to this build's cards; undefined for none. */
export function storedCards(
  setup: ReportSetup | undefined,
): Partial<ReportCards> | undefined {
  const cards: Partial<ReportCards> = {};
  for (const tab of CARD_TABS) {
    const stored = setup?.cards?.[tab];
    if (stored) cards[tab] = reconcileCards(stored, CARD_KEYS[cardPageOf(tab)]);
  }
  return Object.keys(cards).length > 0 ? cards : undefined;
}

/** A card's element id, for scrolling to it. A card that is a whole section has the section's. */
export const cardElementId = (tab: CardTab, card: string) =>
  tab === "spending" || tab === "compare"
    ? `report-card-${card}`
    : sectionId(card);

const COMPARISONS = ["wealth", "income_spending", "debt"];

/**
 * The hidden card a link to `section` was after, or null when what it points at shows. Spending's
 * link is about Where it went. How you compare's is about the comparisons, so it counts as hidden
 * once none of them shows, and Wealth (net worth, the first) brings it back.
 */
export function hiddenTarget(
  section: SectionKey,
  cards: CardState[],
): string | null {
  const hidden = (key: string) => cards.some((c) => c.key === key && c.hidden);
  if (section === "compare") return COMPARISONS.every(hidden) ? "wealth" : null;
  const card = section === "spending" ? "where_it_went" : section;
  return hidden(card) ? card : null;
}
