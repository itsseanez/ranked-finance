import type { CSSProperties } from "react";
import { Figures } from "@/components/Figures";
import { RankCrest } from "@/components/RankCrest";
import { card } from "@/components/styles";
import { text } from "@/features/ranks/text";
import {
  groupLabel,
  rankShareFor,
  sharePercent,
  type PeersView,
} from "@/lib/peers";
import {
  nextRank,
  rankAccent,
  rankBanners,
  rankLook,
  type RanksView,
} from "@/lib/ranks";

/** "Reaching Platinum puts you among the 12% of couples 35–44 who have." Nothing at the top. */
export function NextRankCard({
  view,
  peers,
  className = "",
}: {
  view: RanksView;
  peers: PeersView | undefined;
  className?: string;
}) {
  const next = nextRank(view);
  const share = peers?.usOnly ? undefined : rankShareFor(peers, next?.key);
  if (!next || !share) return null;
  const banner = rankBanners[next.key ?? ""];
  const style = {
    ...(banner && {
      "--banner-light": banner.light,
      "--banner-dark": banner.dark,
    }),
    "--rank-accent": rankAccent(next.key),
  } as CSSProperties;
  return (
    <section
      aria-labelledby="next-rank-peers"
      className={`${card} rank-own rank-row-active overflow-hidden p-6 ${className}`}
      style={style}
    >
      <div className="flex items-start gap-3.5">
        <RankCrest
          rank={next.key ?? null}
          size="md"
          look={rankLook(next, view.ladder ?? [])}
        />
        <div className="min-w-0 flex-1">
          <h2
            id="next-rank-peers"
            className="text-sm font-semibold text-ink/70"
          >
            {text.next.heading}
          </h2>
          <p className="mt-1.5 text-base leading-snug">
            <Figures
              text={text.next.line(
                next.name ?? "",
                sharePercent(share.share),
                groupLabel(share.group),
              )}
            />
          </p>
        </div>
      </div>
    </section>
  );
}
