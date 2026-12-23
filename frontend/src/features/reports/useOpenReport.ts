import { useState } from "react";
import { useSavedReport } from "@/features/reports/api";
import { fromSetup, type SectionState } from "@/features/reports/layout";

/**
 * The open saved report and its sections. The sections start as stored and then hold the user's
 * edits in memory only (nothing is saved until Update). Edits belong to one report: opening another
 * starts from what that one stores, and `reset` starts the open one over.
 */
export function useOpenReport(id: string | null) {
  const detail = useSavedReport(id);
  const stored = fromSetup(detail.data?.setup);
  const [edited, setEdited] = useState<{
    id: string;
    sections: SectionState[];
  } | null>(null);
  const sections = id && edited?.id === id ? edited.sections : stored;

  return {
    detail,
    sections,
    setSections: (
      next: SectionState[] | ((now: SectionState[]) => SectionState[]),
    ) => {
      if (!id) return;
      setEdited((now) => {
        const current = now?.id === id ? now.sections : stored;
        return {
          id,
          sections: typeof next === "function" ? next(current) : next,
        };
      });
    },
    reset: () => setEdited(null),
  };
}
