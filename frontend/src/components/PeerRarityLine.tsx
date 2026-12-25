import { Figures } from "@/components/Figures";
import { atRiskRarity } from "@/lib/at-risk-rarity";
import { peersText } from "@/lib/peers-text";
import { groupLabel, rarityAmount, rankShareFor, usePeers } from "@/lib/peers";
import { achieved } from "@/lib/rank-text";
import {
  belowOwnBar,
  fallsTo,
  type RanksView,
  type RankView,
} from "@/lib/ranks";

type PeerRarityLineProps = {
  /** The household's held rank from the ladder (its key and params), or undefined with none. */
  rank: RankView | undefined;
  /** The ladder: while a rank is at risk, the rarity is for the one it would fall to. */
  view?: RanksView;
  className?: string;
};

/**
 * "About 1 in 5 couples 35–44 have saved 3 months of their expenses.": how rare the held rank is among
 * households like this one (SCF). Below the rank's own bar, how many hold it. While a rank is at risk, how many at the rank it would fall to have saved as much. Renders nothing while loading, for Canada, with no held rank, or
 * for Iron (everyone starts there, so it has no share).
 */
export function PeerRarityLine({
  rank: held,
  view,
  className,
}: PeerRarityLineProps) {
  const peers = usePeers();
  const data = peers.data;
  if (!data || data.usOnly) return null;
  const matched = atRiskRarity(view, data);
  if (matched)
    return (
      <p className={className}>
        <Figures
          text={`${matched.saved} ${peersText.rarityLine(matched.line)}`}
        />
      </p>
    );
  const falling = view && fallsTo(view);
  // At risk of falling to nothing, there's no rank to be rare at.
  const rank = view?.atRisk ? falling : held;
  if (!rank) return null;
  const share = rankShareFor(data, rank.key);
  if (!share) return null;
  const amount = rarityAmount(share.share);
  const group = groupLabel(share.group);
  return (
    <p className={className}>
      <Figures
        text={peersText.rarityLine(
          falling || belowOwnBar(rank)
            ? peersText.rarityHolds(
                amount,
                group,
                falling
                  ? peersText.orHigher(rank.name ?? "")
                  : (rank.name ?? ""),
              )
            : // Peer comparisons are U.S. only, so the household's money is in dollars.
              peersText.rarity(amount, group, achieved(rank, "USD")),
        )}
      />
    </p>
  );
}
