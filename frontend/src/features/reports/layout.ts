import type { components } from "@/lib/api-schema";

/** The report sections, as the layout API names them. */
export type SectionKey =
  | "compare"
  | "cash_flow"
  | "spending"
  | "income_spending"
  | "net_worth"
  | "debt"
  | "assets";

/**
 * One section's place on the page: its order is its index in the list, hidden sections keep
 * their slot (so Show puts them back where they were), and `view` is how it is drawn.
 * Where this list came from (your layout, a saved report) is the caller's business.
 */
export type SectionState = { key: SectionKey; hidden: boolean; view: string };

export type ReportSetup = components["schemas"]["ReportSetup"];

/** The default order, same as the server's. */
export const SECTION_KEYS: SectionKey[] = [
  "compare",
  "cash_flow",
  "spending",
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
      ? [{ key: s.key, hidden: s.hidden ?? false, view: s.view ?? "" }]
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
  key === "spending"
    ? "bars"
    : key === "compare" || key === "debt" || key === "assets"
      ? "list"
      : "chart";

export const toSetup = (sections: SectionState[]): ReportSetup => ({
  sections: sections.map(({ key, hidden, view }) => ({ key, hidden, view })),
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

/** True when every section has the same view in both lists, whatever their order or hidden flags. */
export const sameViews = (a: SectionState[], b: SectionState[]) =>
  a.length === b.length &&
  a.every((s) => b.find((t) => t.key === s.key)?.view === s.view);

export const sameLayout = (a: SectionState[], b: SectionState[]) =>
  a.length === b.length &&
  a.every(
    (s, i) =>
      s.key === b[i].key && s.hidden === b[i].hidden && s.view === b[i].view,
  );
