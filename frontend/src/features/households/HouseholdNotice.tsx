import { X } from "lucide-react";
import { text } from "@/features/households/text";
import {
  clearHouseholdNotice,
  useHouseholdNotice,
} from "@/lib/household-notice";
import { useMe } from "@/lib/me";

/**
 * Says why the app just moved: the person lost access to a household (they were removed while this
 * tab was open) and now works in another one. Shown at the top of the page until dismissed.
 */
export function HouseholdNotice() {
  const lost = useHouseholdNotice();
  const me = useMe();
  if (!lost) return null;
  // Only a fresh answer names where they are now: never the household they just lost.
  const current = me.data?.household;
  const now = current && current.id !== lost.id ? (current.name ?? null) : null;
  return (
    // <output> is announced as a status message.
    <output className="mb-4 flex items-start gap-3 rounded-2xl border border-warn bg-card px-4 py-3 text-[15px]">
      <p className="flex-1">{text.notice.accessEnded(lost.name, now)}</p>
      <button
        type="button"
        aria-label={text.notice.dismiss}
        onClick={clearHouseholdNotice}
        className="grid size-8 shrink-0 place-items-center rounded-lg text-ink/70 hover:bg-ink/5 hover:text-ink focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent"
      >
        <X className="size-4" aria-hidden />
      </button>
    </output>
  );
}
