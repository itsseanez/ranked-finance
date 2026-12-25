import { Figures } from "@/components/Figures";
import { RankMedal } from "@/components/RankMedal";
import { text } from "@/features/ranks/text";
import {
  groupLabel,
  rarityAmount,
  shareFor,
  type PeersView,
} from "@/lib/peers";
import { peersText } from "@/lib/peers-text";
import {
  nextRank,
  percentTo,
  RANK_BANNER,
  rankGlows,
  type RanksView,
} from "@/lib/ranks";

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
  const currency = view.currency ?? "USD";
  const glow = view.rank ? rankGlows[view.rank] : undefined;
  const detail = next ? text.requirement(next, currency) : "";
  return (
    <section
      aria-label={rare ? text.banner.howRare : text.banner.yourRank}
      className="flex flex-wrap items-center gap-x-8 gap-y-5 rounded-2xl bg-accent-fill p-6 text-white"
      // One deep near-black for every rank, so each insignia stands out, with the held rank's
      // color glowing behind it; with no rank it stays the accent.
      style={
        glow
          ? {
              backgroundColor: RANK_BANNER,
              backgroundImage: `radial-gradient(circle at 3.5rem 50%, color-mix(in oklab, ${glow} 55%, transparent), transparent 9rem), linear-gradient(120deg, ${RANK_BANNER}, color-mix(in oklab, ${RANK_BANNER} 86%, ${glow}))`,
            }
          : undefined
      }
    >
      <div className="flex items-center gap-4">
        <RankMedal rank={view.rank ?? null} size="lg" />
        <div className="min-w-0">
          <p className="text-xs font-semibold tracking-wider text-white/80 uppercase">
            {rare ? text.banner.howRare : text.banner.yourRank}
          </p>
          <p className="text-3xl font-bold">{name}</p>
          {rare && (
            <p className="mt-1 text-[17px] text-white/90">
              <Figures
                text={rare.replace(/^./, (c) => c.toUpperCase())}
                strongClassName="font-semibold text-white"
              />
            </p>
          )}
        </div>
      </div>
      <div className="min-w-64 flex-1">
        {next ? (
          <>
            <div className="flex justify-between gap-4">
              <p className="text-[15px] font-semibold">
                {text.banner.nextGoal(
                  next.name ?? "",
                  text.goal(next, currency),
                )}
              </p>
              {percent != null && <p className="font-semibold">{percent}%</p>}
            </div>
            {percent != null && (
              <progress
                className="rank-bar rank-bar-on-accent mt-2 h-2 w-full"
                max={100}
                value={percent}
                aria-label={text.banner.progress(next.name ?? "")}
              />
            )}
            {detail && (
              <p className="mt-2 text-sm text-on-accent-detail">{detail}</p>
            )}
          </>
        ) : (
          <p className="font-semibold">{text.banner.topRank}</p>
        )}
      </div>
    </section>
  );
}
