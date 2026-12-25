import { Figures } from "@/components/Figures";
import { peersText } from "@/lib/peers-text";
import { groupLabel, rarityAmount, shareFor, usePeers } from "@/lib/peers";
import { achieved } from "@/lib/rank-text";
import type { RankView } from "@/lib/ranks";

type PeerRarityLineProps = {
  /** The household's held rank from the ladder (its key and params), or undefined with none. */
  rank: RankView | undefined;
  className?: string;
};

/**
 * "About 1 in 5 couples 35–44 have saved 3 months of their expenses.": how rare the held rank is among
 * households like this one (SCF). Renders nothing while loading, for Canada, with no held rank, or
 * for Iron (everyone starts there, so it has no share).
 */
export function PeerRarityLine({ rank, className }: PeerRarityLineProps) {
  const peers = usePeers();
  const data = peers.data;
  const heldRank = rank?.key;
  if (!data || data.usOnly || !rank || !heldRank) return null;
  const share = shareFor(data, heldRank);
  const group = data.rankShares?.group;
  if (!share || !group) return null;
  return (
    <p className={className}>
      <Figures
        text={peersText.rarityLine(
          // Peer comparisons are U.S. only, so the household's money is in dollars.
          peersText.rarity(
            rarityAmount(share),
            groupLabel(group),
            achieved(rank, "USD"),
          ),
        )}
      />
    </p>
  );
}
