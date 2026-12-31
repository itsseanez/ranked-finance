import { Figures } from "@/components/Figures";
import { RankCrest } from "@/components/RankCrest";
import type { RankLine } from "@/features/reports/api";
import { RecapSection } from "@/features/reports/RecapSection";
import { text } from "@/features/reports/text";
import { formatDate } from "@/lib/money";
import { groupLabel, rankShareFor, rarityAmount, usePeers } from "@/lib/peers";
import { peersText } from "@/lib/peers-text";
import { rankName } from "@/lib/plan-text";
import { achieved } from "@/lib/rank-text";
import { useRanks } from "@/lib/ranks";

/**
 * The household's rank on the period's last day, how rare holding it is (SCF, U.S. households only),
 * and every rank earned or dropped along the way. Never today's at-risk countdown: a recap looks
 * back.
 */
export function RecapRankSection({
  line,
  to,
  householdNote,
  rankAtStart,
  currency,
}: {
  line: RankLine;
  /** The last day the recap covers. */
  to: string;
  /** Show the note saying the rank is the whole household's (multi-person Just me view). */
  householdNote: boolean;
  /** The yearly recap's rank on January 1 (null with none); left out on a monthly one. */
  rankAtStart?: string | null;
  currency: string;
}) {
  const t = text.recaps.rank;
  const ladder = useRanks().data?.ladder ?? [];
  const peers = usePeers().data;
  const held = line.held ?? null;
  const name = (key: string) => rankName(key, ladder);
  const changes = line.changes ?? [];
  const rank = ladder.find((r) => r.key === held);
  // Everyone with an account holds Iron, so its share says nothing.
  const share =
    peers?.usOnly || held === "iron"
      ? undefined
      : rankShareFor(peers, held ?? undefined);
  const rarity =
    rank && share
      ? peersText.rarityLine(
          peersText.rarity(
            rarityAmount(share.share),
            groupLabel(share.group),
            achieved(rank, currency),
          ),
        )
      : null;
  return (
    <RecapSection title={t.title}>
      <div className="flex flex-col gap-4">
        <div className="flex items-center gap-4">
          <RankCrest rank={held} size="xl" />
          <div className="min-w-0">
            <p className="text-sm text-ink/70">{t.asOf(formatDate(to))}</p>
            <p className="text-2xl font-semibold">
              {held ? name(held) : t.unranked}
            </p>
            {rankAtStart !== undefined && rankAtStart !== held && (
              <p className="text-[15px]">
                {rankAtStart
                  ? t.startedAt(name(rankAtStart))
                  : t.startedUnranked}
              </p>
            )}
            {rarity && (
              <p className="mt-1 text-[15px] text-ink/70">
                <Figures
                  text={rarity}
                  strongClassName="font-semibold text-ink"
                />
              </p>
            )}
          </div>
        </div>
        {changes.length > 0 ? (
          <ul aria-label={t.changes} className="flex flex-wrap gap-x-6 gap-y-2">
            {changes.map((change, i) => {
              const date = change.date ? formatDate(change.date) : "";
              return (
                <li key={i} className="flex items-center gap-2 text-sm">
                  <RankCrest rank={change.rank ?? null} size="sm" />
                  <span
                    className={change.kind === "dropped" ? "text-debt" : ""}
                  >
                    {change.kind === "dropped"
                      ? text.rank.dropped(
                          change.rank ? name(change.rank) : null,
                          date,
                        )
                      : text.rank.earned(name(change.rank ?? ""), date)}
                  </span>
                </li>
              );
            })}
          </ul>
        ) : (
          <p className="text-sm text-ink/70">{t.noChanges}</p>
        )}
        {householdNote && <p className="text-sm text-ink/70">{t.household}</p>}
      </div>
    </RecapSection>
  );
}
