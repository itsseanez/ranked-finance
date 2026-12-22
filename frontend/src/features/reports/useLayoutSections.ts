import { useEffect, useRef, useState } from "react";
import { useReportLayout, useSaveReportLayout } from "@/features/reports/api";
import {
  fromSetup,
  sameLayout,
  toSetup,
  type SectionState,
} from "@/features/reports/layout";

const SAVE_DELAY_MS = 500;

/**
 * The page's sections (order, hidden, views) and the saving of your layout.
 *
 * `sections` is a plain SectionState[]; it starts from your layout and stays whatever the user
 * last made it. Pass `enabled: false` while something else owns the sections (an open saved
 * report): edits then change the page only, and nothing is sent to your layout.
 * A save waits until changes pause; a failed one keeps the change and offers `retry`.
 */
export function useLayoutSections(enabled = true) {
  const layout = useReportLayout();
  const save = useSaveReportLayout();
  const saved = fromSetup(layout.data?.setup);
  const [edited, setSections] = useState<SectionState[] | null>(null);
  const sections = edited ?? saved;
  const lastSent = useRef<SectionState[] | null>(null);
  const { mutate } = save;

  useEffect(() => {
    if (!enabled || edited === null || !layout.data) return;
    const onServer = fromSetup(layout.data.setup);
    if (sameLayout(edited, onServer)) return;
    if (lastSent.current && sameLayout(edited, lastSent.current)) return;
    const timer = setTimeout(() => {
      lastSent.current = edited;
      mutate(toSetup(edited));
    }, SAVE_DELAY_MS);
    return () => clearTimeout(timer);
  }, [enabled, edited, layout.data, mutate]);

  return {
    sections,
    /** Takes the next list, or a function of the current one. */
    setSections: (
      next: SectionState[] | ((now: SectionState[]) => SectionState[]),
    ) =>
      setSections((now) =>
        typeof next === "function" ? next(now ?? saved) : next,
      ),
    /** True until your layout has loaded (or failed, which falls back to the default order). */
    isPending: layout.isPending,
    saveFailed: save.isError,
    retry: () => {
      lastSent.current = sections;
      mutate(toSetup(sections));
    },
  };
}
