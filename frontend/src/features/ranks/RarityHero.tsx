import { RankMedal } from "@/components/RankMedal";
import { text } from "@/features/ranks/text";
import {
  groupLabel,
  rarityAmount,
  shareFor,
  type PeersView,
} from "@/lib/peers";
import { peersText } from "@/lib/peers-text";
import { nextRank, percentTo, type RanksView } from "@/lib/ranks";

/**
 * The purple band: the held rank, how rare it is among households like this one (SCF), and how far
 * along the next rank is. Without a share (Canada, Iron, no rank, or still loading) it shows the
 * rank and progress alone.
 */
export function RarityHero({
  view,
  peers,
}: {
  view: RanksView;
  peers: PeersView | undefined;
}) {
  const current = (view.ladder ?? []).find((r) => r.key === view.rank);
  const name = current?.name ?? text.banner.unranked;
  const next = nextRank(view);
  const percent = percentTo(view);
  const share = peers?.usOnly ? undefined : shareFor(peers, view.rank);
  const group = peers?.rankShares?.group;
  const rare =
    share && group && current
      ? peersText.rarity(rarityAmount(share), groupLabel(group), name)
      : null;
  return (
    <section
      aria-label={rare ? text.banner.howRare : text.banner.yourRank}
      className="flex flex-col gap-5 rounded-2xl bg-accent-fill p-6 text-white"
    >
      <p className="text-xs font-semibold tracking-wider text-white/80 uppercase">
        {rare ? text.banner.howRare : text.banner.yourRank}
      </p>
      <div className="flex items-center gap-4">
        <RankMedal rank={view.rank ?? null} size="lg" />
        <div className="min-w-0">
          <p className="text-3xl font-bold">{name}</p>
          {rare && (
            <p className="mt-1 text-[17px] text-white/90">
              {rare.replace(/^./, (c) => c.toUpperCase())}
            </p>
          )}
        </div>
      </div>
      {next ? (
        <div>
          <p className="text-[15px] font-semibold">
            {percent != null
              ? text.banner.percentTo(percent, next.name ?? "")
              : text.banner.next(next.name ?? "")}
          </p>
          {percent != null && (
            <progress
              className="rank-bar rank-bar-on-accent mt-2 h-2 w-full max-w-md"
              max={100}
              value={percent}
              aria-label={text.banner.progress(next.name ?? "")}
            />
          )}
        </div>
      ) : (
        <p className="font-semibold">{text.banner.topRank}</p>
      )}
    </section>
  );
}
