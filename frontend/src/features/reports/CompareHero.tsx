import { RankBanner } from "@/components/RankBanner";
import { RankCrest } from "@/components/RankCrest";
import type { RankLine as RankLineView } from "@/features/reports/api";
import { text } from "@/features/reports/text";
import { formatDate } from "@/lib/money";
import { usePeers } from "@/lib/peers";
import { rankName } from "@/lib/plan-text";
import { useRanks } from "@/lib/ranks";

/**
 * The top of How you compare: the Ranks page's own banner, so both say the same thing about the
 * rank held today, then every rank earned or dropped inside the report's range.
 */
export function CompareHero({ line }: { line: RankLineView }) {
  // Shares its cache with Home and Ranks; until it loads, the report's own rank is shown alone.
  const ranks = useRanks().data;
  const peers = usePeers().data;
  const name = (key: string | undefined) => rankName(key, ranks?.ladder ?? []);
  const changes = line.changes ?? [];
  return (
    <RankBanner view={ranks ?? { rank: line.held }} peers={peers} to="/ranks">
      {changes.length > 0 && (
        <ul
          aria-label={text.rank.changesLabel}
          className="flex w-full flex-wrap gap-x-6 gap-y-2"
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
                <RankCrest rank={change.rank ?? null} size="sm" />
                <span className={change.kind === "dropped" ? "text-debt" : ""}>
                  {label}
                </span>
              </li>
            );
          })}
        </ul>
      )}
    </RankBanner>
  );
}
