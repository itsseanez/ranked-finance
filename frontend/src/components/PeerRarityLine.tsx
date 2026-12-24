import { peersText } from "@/lib/peers-text";
import { groupLabel, rarityAmount, shareFor, usePeers } from "@/lib/peers";

type PeerRarityLineProps = {
  /** The household's held rank key ("gold"), or null when it holds none. */
  heldRank: string | null;
  /** The rank's display name from the ladder; defaults to the key with a capital. */
  rankName?: string;
  className?: string;
};

/**
 * "Gold · about 1 in 5 couples 35–44 have reached Gold": the held rank and how rare it is among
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
      {peersText.rarityLine(
        name,
        peersText.rarity(rarityAmount(share), groupLabel(group), name),
      )}
    </p>
  );
}
