import { Figures } from "@/components/Figures";
import { peersText } from "@/lib/peers-text";
import { groupLabel, rarityAmount, shareFor, usePeers } from "@/lib/peers";
import { scaledToExpenses } from "@/lib/ranks";

type PeerRarityLineProps = {
  /** The household's held rank key ("gold"), or null when it holds none. */
  heldRank: string | null;
  /** The rank's display name from the ladder; defaults to the key with a capital. */
  rankName?: string;
  className?: string;
};

/**
 * "About 1 in 5 couples 35–44 have reached Gold.": how rare the held rank is among
 * households like this one (SCF). Renders nothing while loading, for Canada, with no held rank, or
 * for Iron (everyone starts there, so it has no share).
 */
export function PeerRarityLine({
  heldRank,
  rankName,
  className,
}: PeerRarityLineProps) {
  const peers = usePeers();
  const data = peers.data;
  if (!data || data.usOnly || !heldRank) return null;
  const share = shareFor(data, heldRank);
  const group = data.rankShares?.group;
  if (!share || !group) return null;
  const name = rankName ?? heldRank.replace(/^./, (c) => c.toUpperCase());
  return (
    <p className={className}>
      <Figures
        text={peersText.rarityLine(
          peersText.rarity(
            rarityAmount(share),
            groupLabel(group),
            name,
            scaledToExpenses(heldRank),
          ),
        )}
      />
    </p>
  );
}
