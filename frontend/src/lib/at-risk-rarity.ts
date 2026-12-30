import {
  groupLabel,
  rarityAmount,
  savingsFor,
  type PeersView,
} from "@/lib/peers";
import { peersText } from "@/lib/peers-text";
import { savedAmount, savedLine } from "@/lib/rank-text";
import { fallsTo, type RanksView } from "@/lib/ranks";

/**
 * While a rank is at risk: what the household has saved, and how many of the households at the rank
 * it would fall to, or lower, have saved as much. A rank that isn't measured in savings (Silver,
 * say) takes the amount from the held rank. Undefined when nothing is at risk or no figure fits.
 * The Ranks banner and the Compare tab share it, so they never disagree.
 */
export function atRiskRarity(
  view: RanksView | undefined,
  peers: PeersView | undefined,
): { saved: string; line: string } | undefined {
  const falling = view && fallsTo(view);
  if (!falling) return undefined;
  const held = view.ladder?.find((r) => r.key === view.rank);
  const source = savedAmount(falling) ? falling : held;
  const amount = source && savedAmount(source);
  const saved = source && savedLine(source, view.currency ?? "USD");
  if (!amount || !saved) return undefined;
  const found = savingsFor(peers, falling.key, amount, source.key);
  if (!found) return undefined;
  return {
    saved,
    line: peersText.rarityAchieved(
      rarityAmount(found.share, found.fewer),
      groupLabel(found.group),
      falling.name ?? "",
      falling.key === "iron",
    ),
  };
}
