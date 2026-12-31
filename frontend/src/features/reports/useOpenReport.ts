import { useState } from "react";
import { useSavedReport } from "@/features/reports/api";
import {
  reportCards,
  storedCards,
  type CardTab,
  type ReportCards,
} from "@/features/reports/cards";
import { fromSetup, type SectionState } from "@/features/reports/layout";
import type { CardState } from "@/lib/card-layouts";

type Edits = {
  id: string;
  sections?: SectionState[];
  cards?: Partial<ReportCards>;
};

/**
 * The open saved report, its sections, and its cards. Both start as stored and then hold the
 * user's edits in memory only (nothing is saved until Update). Edits belong to one report: opening
 * another starts from what that one stores, and `reset` starts the open one over.
 */
export function useOpenReport(id: string | null) {
  const detail = useSavedReport(id);
  const stored = fromSetup(detail.data?.setup);
  const cards = storedCards(detail.data?.setup);
  const [edits, setEdits] = useState<Edits | null>(null);
  const edited = id !== null && edits?.id === id ? edits : null;

  const edit = (change: (now: Edits) => Edits) => {
    if (!id) return;
    setEdits((now) => change(now?.id === id ? now : { id }));
  };

  return {
    detail,
    sections: edited?.sections ?? stored,
    setSections: (
      next: SectionState[] | ((now: SectionState[]) => SectionState[]),
    ) =>
      edit((now) => ({
        ...now,
        sections:
          typeof next === "function" ? next(now.sections ?? stored) : next,
      })),
    /** Every tab's cards: edited here, else the report's, else your own layout's. */
    cardsOver: (yours: ReportCards): ReportCards =>
      reportCards((tab) => edited?.cards?.[tab] ?? cards?.[tab] ?? yours[tab]),
    setCards: (tab: CardTab, next: CardState[]) =>
      edit((now) => ({ ...now, cards: { ...now.cards, [tab]: next } })),
    reset: () => setEdits(null),
  };
}
