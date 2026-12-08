import { RankMedal } from "@/components/RankMedal";
import { text } from "@/features/ranks/text";
import { formatDate } from "@/lib/money";
import type { RanksView } from "@/lib/ranks";

/** Every rank change, newest first. A drop is written plainly, beside the rise it follows. */
export function RankHistory({ view }: { view: RanksView }) {
  const ladder = view.ladder ?? [];
  const entries = view.history ?? [];
  return (
    <section
      aria-labelledby="rank-history"
      className="rounded-2xl border border-line bg-card p-6"
    >
      <h2
        id="rank-history"
        className="text-xs font-semibold tracking-wider text-ink/70 uppercase"
      >
        {text.history.heading}
      </h2>
      {entries.length === 0 ? (
        <p className="mt-4 text-sm text-ink/70">{text.history.empty}</p>
      ) : (
        <>
          <ul className="mt-4 space-y-3">
            {entries.map((entry, i) => (
              <li key={i} className="flex items-center gap-3">
                <RankMedal rank={entry.rank ?? null} size="sm" />
                <span className="flex-1 text-sm font-semibold">
                  {text.history.line(entry, ladder)}
                </span>
                <span className="text-sm text-ink/70">
                  {entry.date ? formatDate(entry.date) : ""}
                </span>
              </li>
            ))}
          </ul>
          <p className="mt-4 border-t border-line pt-4 text-sm text-ink/70">
            {text.history.note}
          </p>
        </>
      )}
    </section>
  );
}
