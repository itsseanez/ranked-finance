import type { CSSProperties } from "react";
import { Figures } from "@/components/Figures";
import { RankMedal } from "@/components/RankMedal";
import { text } from "@/features/ranks/text";
import {
  depthFor,
  groupLabel,
  rarityAmount,
  rankShareFor,
  type PeersView,
} from "@/lib/peers";
import { peersText } from "@/lib/peers-text";
import { achieved, freedom, savedAmount, savedLine } from "@/lib/rank-text";
import { nextRank, percentTo, rankBanners, type RanksView } from "@/lib/ranks";

/**
 * The rank band, in the held rank's own colors (purple with none): the held rank, how rare it is
 * among households like this one (SCF), and how far along the next rank is. Without a share
 * (Canada, Iron, no rank, or still loading) it shows the rank and progress alone.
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
  // Below the rank's own bar (at risk, or held on its 30-day average) the figures count people who
  // still meet it, so there's nothing rare to claim: only what you've saved shows.
  const progress = current?.progress;
  const belowBar =
    progress?.kind === "target" &&
    Number(progress.current) < Number(progress.target);
  const usable = peers?.usOnly || belowBar ? undefined : peers;
  const share = rankShareFor(usable, view.rank);
  // Your own number first where the rank is savings ("You've saved $X, 25 years of your
  // expenses."), then how many did the same; otherwise what holding the rank means.
  const saved = current ? savedLine(current, view.currency ?? "USD") : null;
  // Where the rank is savings, how rare your own amount is comes first, then the floored share.
  const amount = current ? savedAmount(current) : null;
  const depth = amount ? depthFor(usable, view.rank, amount) : undefined;
  const peersLine =
    depth && current
      ? peersText.rarityDepth(
          rarityAmount(depth.share, depth.fewer),
          groupLabel(depth.group),
          name,
          depth.step,
          depth.unit,
        )
      : share && current
        ? saved
          ? peersText.rarityDone(
              rarityAmount(share.share),
              groupLabel(share.group),
            )
          : peersText.rarity(
              rarityAmount(share.share),
              groupLabel(share.group),
              achieved(current, view.currency ?? "USD"),
            )
        : null;
  const capitalize = (line: string) =>
    line.replace(/^./, (c) => c.toUpperCase());
  const rare = peersLine
    ? saved
      ? `${saved} ${capitalize(peersLine)}.`
      : peersLine
    : saved;
  // Not while the rank is at risk: the promise isn't safe, and the at-risk card has the fix.
  const freed = current && !view.atRisk ? freedom(current) : "";
  const currency = view.currency ?? "USD";
  const banner = view.rank ? rankBanners[view.rank] : undefined;
  const detail = next ? text.requirement(next, currency) : "";
  return (
    <section
      aria-label={peersLine ? text.banner.howRare : text.banner.yourRank}
      // The held rank's own banner (rank-banner in theme.css: a pale tint with dark text in light
      // mode, a deep tone with white text in dark mode); with no rank it stays the purple accent.
      className={`flex flex-wrap items-center gap-x-8 gap-y-5 rounded-2xl p-6 ${banner ? "rank-banner" : "bg-accent-fill text-white"}`}
      style={
        banner
          ? ({
              "--banner-light": banner.light,
              "--banner-dark": banner.dark,
            } as CSSProperties)
          : undefined
      }
    >
      <div className="flex items-center gap-4">
        <RankMedal rank={view.rank ?? null} size="lg" />
        <div className="min-w-0">
          <p
            className={`text-xs font-semibold tracking-wider uppercase ${banner ? "rank-banner-soft" : "text-white/80"}`}
          >
            {peersLine ? text.banner.howRare : text.banner.yourRank}
          </p>
          <p className="text-3xl font-bold">{name}</p>
          {rare && (
            <p
              className={`mt-1 text-[17px] ${banner ? "rank-banner-text" : "text-white/90"}`}
            >
              <Figures
                text={capitalize(rare)}
                strongClassName={
                  banner
                    ? "font-semibold rank-banner-strong"
                    : "font-semibold text-white"
                }
              />
            </p>
          )}
          {/* What this rank frees you to do (Legend: that you don't have to work anymore). */}
          {freed && (
            <p
              className={`mt-2 text-[15px] font-semibold ${banner ? "rank-banner-strong" : ""}`}
            >
              {freed}
            </p>
          )}
        </div>
      </div>
      {next && (
        <div className="min-w-64 flex-1">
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
                className={`rank-bar mt-2 h-2 w-full ${banner ? "rank-bar-on-banner" : "rank-bar-on-accent"}`}
                max={100}
                value={percent}
                aria-label={text.banner.progress(next.name ?? "")}
              />
            )}
            {detail && (
              <p
                className={`mt-2 text-sm ${banner ? "rank-banner-detail" : "text-on-accent-detail"}`}
              >
                <Figures
                  text={detail}
                  strongClassName={
                    banner
                      ? "font-semibold rank-banner-strong"
                      : "font-semibold text-white"
                  }
                />
              </p>
            )}
          </>
        </div>
      )}
    </section>
  );
}
