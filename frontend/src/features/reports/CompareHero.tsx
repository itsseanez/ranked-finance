import { Link } from "react-router";
import { PeerRarityLine } from "@/components/PeerRarityLine";
import { RankMedal } from "@/components/RankMedal";
import { card } from "@/components/styles";
import type { RankLine as RankLineView } from "@/features/reports/api";
import { text } from "@/features/reports/text";
import { formatDate } from "@/lib/money";
import { rankName } from "@/lib/plan-text";
import { useRanks } from "@/lib/ranks";

/**
 * The top of How you compare: the rank held today, how rare it is among households like this one
 * (U.S. only, when the peers data has a share), then every rank earned or dropped inside the
 * report's range. It took over the rank card (spec, Decided: Hero).
 */
export function CompareHero({ line }: { line: RankLineView }) {
  // Rank names are data; the ladder has them (and shares its cache with Home and Ranks).
  const ladder = useRanks().data?.ladder ?? [];
  const name = (key: string | undefined) => rankName(key, ladder);
  const held = line.held ?? null;
  const changes = line.changes ?? [];
  return (
    <section
      aria-label={text.rank.label}
      className={`${card} flex flex-wrap items-center gap-x-8 gap-y-4 px-5 py-4`}
    >
      <div className="flex flex-col gap-0.5">
        <Link
          to="/ranks"
          className="flex items-center gap-3 rounded-xl focus-visible:outline-2 focus-visible:outline-offset-4 focus-visible:outline-accent"
        >
          <RankMedal rank={held} size="md" />
          <span className="text-[15px] font-semibold">
            {held ? text.rank.held(name(held)) : text.rank.unranked}
          </span>
        </Link>
        {/* The household's rank in both views, so the rarity is too. */}
        <PeerRarityLine
          heldRank={held}
          rankName={held ? name(held) : undefined}
          className="pl-12 text-sm text-ink/70"
        />
      </div>
      {changes.length === 0 ? (
        <p className="text-sm text-ink/70">{text.rank.noChanges}</p>
      ) : (
        <ul
          aria-label={text.rank.changesLabel}
          className="flex flex-wrap gap-x-6 gap-y-2"
        >
          {changes.map((change, i) => {
            const date = change.date ? formatDate(change.date) : "";
            const label =
              change.kind === "dropped"
                ? text.rank.dropped(
                    change.rank ? name(change.rank) : null,
                    date,
                  )
                : text.rank.earned(name(change.rank), date);
            return (
              <li key={i} className="flex items-center gap-2 text-sm">
                <RankMedal rank={change.rank ?? null} size="sm" />
                <span className={change.kind === "dropped" ? "text-debt" : ""}>
                  {label}
                </span>
              </li>
            );
          })}
        </ul>
      )}
    </section>
  );
}
