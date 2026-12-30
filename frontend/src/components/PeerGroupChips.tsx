import type { ReactNode } from "react";
import { groupChips, type GroupView } from "@/lib/peers";
import { peersText } from "@/lib/peers-text";

/**
 * "Compared with (Single men) (Under 35) (Living with parents)", the group as chips (like the How
 * you compare mockup), with `end` at the row's right end: what's compared on Reports, whose About
 * you sets the group and a link to edit it on Ranks. Wraps under the chips at phone width.
 */
export function PeerGroupChips({
  group,
  end,
}: {
  group: GroupView;
  end?: ReactNode;
}) {
  return (
    <div className="flex flex-wrap items-center gap-x-4 gap-y-2">
      <div className="flex flex-wrap items-center gap-2">
        <span className="text-sm text-ink/70">{peersText.comparedWith}</span>
        <ul
          aria-label={peersText.comparedWith}
          className="flex flex-wrap gap-1.5"
        >
          {groupChips(group).map((chip) => (
            <li
              key={chip}
              className="inline-flex h-8 items-center rounded-full border border-line bg-card px-3 text-sm font-medium"
            >
              {chip}
            </li>
          ))}
        </ul>
      </div>
      {end && (
        <div className="flex flex-wrap items-center gap-x-4 gap-y-1 text-sm text-ink/60 sm:ml-auto">
          {end}
        </div>
      )}
    </div>
  );
}
