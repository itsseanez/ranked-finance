import type { components } from "@/lib/api-schema";

/** The report sections, as the layout API names them. */
export type SectionKey =
  | "compare"
  | "cash_flow"
  | "spending"
  | "income"
  | "income_spending"
  | "net_worth"
  | "debt"
  | "assets";

/**
 * One section's place on the page: its order is its index in the list, hidden sections keep
 * their slot (so Show puts them back where they were), and `view` is how it is drawn.
 * Where this list came from (your layout, a saved report) is the caller's business.
 */
export type SectionState = {
  key: SectionKey;
  hidden: boolean;
  view: string;
  /**
   * Views of cards inside the section (Spending: `merchants`, Income: `by`); a missing card reads
   * as its default (`defaultCardView`).
   */
  cardViews?: Record<string, string>;
};

export type ReportSetup = components["schemas"]["ReportSetup"];

/** The default order, same as the server's. */
export const SECTION_KEYS: SectionKey[] = [
  "compare",
  "cash_flow",
  "spending",
  "income",
  "income_spending",
  "net_worth",
  "debt",
  "assets",
];

export const isSectionKey = (key: string | undefined): key is SectionKey =>
  SECTION_KEYS.some((k) => k === key);

/** The section list from a setup; the server already reconciled it to the known sections. */
export function fromSetup(setup: ReportSetup | undefined): SectionState[] {
  const listed = (setup?.sections ?? []).flatMap((s) =>
    isSectionKey(s.key)
      ? [
          {
            key: s.key,
            hidden: s.hidden ?? false,
            view: s.view ?? "",
            ...(s.cardViews && { cardViews: s.cardViews }),
          },
        ]
      : [],
  );
  const missing = SECTION_KEYS.filter((k) => !listed.some((s) => s.key === k));
  return [
    ...listed,
    ...missing.map((key) => ({ key, hidden: false, view: defaultView(key) })),
  ].map((s) => ({ ...s, view: s.view || defaultView(s.key) }));
}

/** The peer sections have one view, a list. */
export const defaultView = (key: SectionKey) =>
  key === "spending" || key === "income"
    ? "bars"
    : key === "compare" || key === "debt" || key === "assets"
      ? "list"
      : "chart";

/**
 * A card's view when none is stored: Income's `by` switch reads By category, every other card
 * (Spending's `merchants`) Bars.
 */
export const defaultCardView = (card: string) =>
  card === "by" ? "category" : "bars";

/**
 * One section as the server stores it. Card views on their default are left out, and the field
 * goes only when one remains, so a setup without card views stays as it was.
 */
export function sectionSetup({ key, hidden, view, cardViews }: SectionState) {
  const chosen = Object.fromEntries(
    Object.entries(cardViews ?? {}).filter(
      ([card, v]) => v !== defaultCardView(card),
    ),
  );
  return {
    key,
    hidden,
    view,
    ...(Object.keys(chosen).length > 0 && { cardViews: chosen }),
  };
}

export const toSetup = (sections: SectionState[]): ReportSetup => ({
  sections: sections.map(sectionSetup),
});

/** A copy with `key` moved to index `toIndex`; the others keep their relative order. */
export function move(
  sections: SectionState[],
  key: SectionKey,
  toIndex: number,
): SectionState[] {
  const from = sections.findIndex((s) => s.key === key);
  if (from < 0) return sections;
  const next = [...sections];
  const [item] = next.splice(from, 1);
  next.splice(toIndex, 0, item);
  return next;
}

const update = (
  sections: SectionState[],
  key: SectionKey,
  change: Partial<SectionState>,
) => sections.map((s) => (s.key === key ? { ...s, ...change } : s));

export const setHidden = (
  sections: SectionState[],
  key: SectionKey,
  hidden: boolean,
) => update(sections, key, { hidden });

export const setView = (
  sections: SectionState[],
  key: SectionKey,
  view: string,
) => update(sections, key, { view });

export const setCardView = (
  sections: SectionState[],
  key: SectionKey,
  card: string,
  view: string,
) =>
  sections.map((s) =>
    s.key === key ? { ...s, cardViews: { ...s.cardViews, [card]: view } } : s,
  );

/** A card's view, its default when none is stored. */
export const cardViewOf = (section: SectionState | undefined, card: string) =>
  section?.cardViews?.[card] ?? defaultCardView(card);

/** True when both have the same card views, a missing one counting as its default. */
const sameCardViews = (a: SectionState, b: SectionState | undefined) => {
  const cards = new Set([
    ...Object.keys(a.cardViews ?? {}),
    ...Object.keys(b?.cardViews ?? {}),
  ]);
  return [...cards].every(
    (card) => cardViewOf(a, card) === cardViewOf(b, card),
  );
};

/**
 * True when every section has the same view (and card views) in both lists, whatever their order
 * or hidden flags.
 */
export const sameViews = (a: SectionState[], b: SectionState[]) =>
  a.length === b.length &&
  a.every((s) => {
    const other = b.find((t) => t.key === s.key);
    return other?.view === s.view && sameCardViews(s, other);
  });

export const sameLayout = (a: SectionState[], b: SectionState[]) =>
  a.length === b.length &&
  a.every(
    (s, i) =>
      s.key === b[i].key &&
      s.hidden === b[i].hidden &&
      s.view === b[i].view &&
      sameCardViews(s, b[i]),
  );
