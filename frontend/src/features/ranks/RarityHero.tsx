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
  rankBanners,
  rankColors,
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
  const banner = view.rank ? rankBanners[view.rank] : undefined;
  // Legend's ink color turns grey in dark mode, so its banner lifts toward its antique gold.
  const lift =
    view.rank === "legend"
      ? "#a07a35"
      : (rankColors[view.rank ?? ""] ?? banner);
  const detail = next ? text.requirement(next, currency) : "";
  return (
    <section
      aria-label={rare ? text.banner.howRare : text.banner.yourRank}
      className="flex flex-wrap items-center gap-x-8 gap-y-5 rounded-2xl bg-accent-fill p-6 text-white"
      // The banner takes the held rank's color (a deep tone, lifting toward the rank's own color
      // at the far end); with no rank it stays the accent.
      style={
        banner
          ? {
              backgroundColor: banner,
              backgroundImage: `linear-gradient(120deg, ${banner} 35%, color-mix(in oklab, ${banner} 72%, ${lift}))`,
            }
          : undefined
      }
    >
      <div className="flex items-center gap-4">
        {/* A soft light disc seats the insignia, so it never sinks into a banner of its own color. */}
        <span className="grid size-16 shrink-0 place-items-center rounded-full bg-white/15 ring-1 ring-white/25">
          <RankMedal rank={view.rank ?? null} size="lg" />
        </span>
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
