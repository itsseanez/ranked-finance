import { Figures } from "@/components/Figures";
import { text } from "@/features/ranks/text";
import {
  groupLabel,
  rankShareFor,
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
  const share = peers?.usOnly ? undefined : rankShareFor(peers, next?.key);
  if (!next || !share) return null;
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
            sharePercent(share.share),
            groupLabel(share.group),
          )}
        />
      </p>
    </section>
  );
}
