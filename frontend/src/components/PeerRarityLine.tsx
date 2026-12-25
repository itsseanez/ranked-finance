import { Figures } from "@/components/Figures";
import { peersText } from "@/lib/peers-text";
import { groupLabel, rarityAmount, rankShareFor, usePeers } from "@/lib/peers";
import { achieved } from "@/lib/rank-text";
import { belowOwnBar, type RankView } from "@/lib/ranks";

type PeerRarityLineProps = {
  /** The household's held rank from the ladder (its key and params), or undefined with none. */
  rank: RankView | undefined;
  /** The rank an at-risk household would fall to (`fallsTo`); its rarity shows instead. */
  falling?: RankView;
  className?: string;
};

/**
 * "About 1 in 5 couples 35–44 have saved 3 months of their expenses.": how rare the held rank is among
 * households like this one (SCF). Below the rank's own bar, how many hold it. Renders nothing while loading, for Canada, with no held rank, or
 * for Iron (everyone starts there, so it has no share).
 */
export function PeerRarityLine({
  rank: held,
  falling,
  className,
}: PeerRarityLineProps) {
  const peers = usePeers();
  const data = peers.data;
  const rank = falling ?? held;
  if (!data || data.usOnly || !rank) return null;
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
