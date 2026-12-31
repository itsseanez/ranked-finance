import { RankCrest } from "@/components/RankCrest";
import { text } from "@/features/ranks/text";
import { formatDate } from "@/lib/money";
import type { RanksView } from "@/lib/ranks";
import { card } from "@/components/styles";

/** Every rank change, newest first. A drop is written plainly, beside the rise it follows. */
export function RankHistory({ view }: { view: RanksView }) {
  const ladder = view.ladder ?? [];
  const entries = view.history ?? [];
  return (
    <section
      aria-labelledby="rank-history"
      className={`${card} flex flex-col p-6`}
    >
      <h2 id="rank-history" className="text-sm font-semibold text-ink/70">
        {text.history.heading}
      </h2>
      {entries.length === 0 ? (
        <p className="mt-3 text-sm text-ink/70">{text.history.empty}</p>
      ) : (
        <>
          <ul className="mt-4 mb-4 divide-y divide-line/70">
            {entries.map((entry, i) => (
              <li
                key={i}
                className="flex items-center gap-3 py-2.5 first:pt-0 last:pb-0"
              >
                <RankCrest rank={entry.rank ?? null} size="sm" />
                <span className="min-w-0 flex-1 text-sm leading-snug font-semibold">
                  {/* Newest first, so the entry after this one is the rank held before it. */}
                  {text.history.line(
                    entry,
                    ladder,
                    i + 1 < entries.length
                      ? (entries[i + 1].rank ?? null)
                      : undefined,
                  )}
                </span>
                <span className="shrink-0 text-[13px] text-ink/70 tabular-nums">
                  {entry.date ? formatDate(entry.date) : ""}
                </span>
              </li>
            ))}
          </ul>
          <p className="mt-auto border-t border-line pt-3.5 text-xs leading-relaxed text-ink/70">
            {text.history.note}
          </p>
        </>
      )}
    </section>
  );
}
