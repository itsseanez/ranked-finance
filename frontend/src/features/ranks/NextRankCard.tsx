import { Figures } from "@/components/Figures";
import { text } from "@/features/ranks/text";
import {
  groupLabel,
  shareFor,
  sharePercent,
  type PeersView,
} from "@/lib/peers";
import { nextRank, type RanksView } from "@/lib/ranks";

/** "Reaching Platinum puts you among the 12% of couples 35–44 who have." Nothing at the top. */
export function NextRankCard({
  view,
  peers,
}: {
  view: RanksView;
  peers: PeersView | undefined;
}) {
  const next = nextRank(view);
  const share = peers?.usOnly ? undefined : shareFor(peers, next?.key);
  const group = peers?.rankShares?.group;
  if (!next || !share || !group) return null;
  return (
    <section
      aria-labelledby="next-rank-peers"
      className="rounded-2xl bg-ink/5 p-6"
    >
      <h2 id="next-rank-peers" className="text-sm font-semibold text-ink/70">
        {text.next.heading}
      </h2>
      <p className="mt-2 text-[17px]">
        <Figures
          text={text.next.line(
            next.name ?? "",
            sharePercent(share),
            groupLabel(group),
          )}
        />
      </p>
    </section>
  );
}
