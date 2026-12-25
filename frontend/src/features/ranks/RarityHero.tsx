import type { CSSProperties } from "react";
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
import { achieved } from "@/lib/rank-text";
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
  const share = peers?.usOnly ? undefined : shareFor(peers, view.rank);
  const group = peers?.rankShares?.group;
  const rare =
    share && group && current
      ? peersText.rarity(
          rarityAmount(share),
          groupLabel(group),
          achieved(current, view.currency ?? "USD"),
        )
      : null;
  const currency = view.currency ?? "USD";
  const banner = view.rank ? rankBanners[view.rank] : undefined;
  const detail = next ? text.requirement(next, currency) : "";
  return (
    <section
      aria-label={rare ? text.banner.howRare : text.banner.yourRank}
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
            {rare ? text.banner.howRare : text.banner.yourRank}
          </p>
          <p className="text-3xl font-bold">{name}</p>
          {rare && (
            <p
              className={`mt-1 text-[17px] ${banner ? "rank-banner-text" : "text-white/90"}`}
            >
              <Figures
                text={rare.replace(/^./, (c) => c.toUpperCase())}
                strongClassName={
                  banner
                    ? "font-semibold rank-banner-strong"
                    : "font-semibold text-white"
                }
              />
            </p>
          )}
          {/* At the top there's no next goal, so the line sits with the rank, not in a column of
              its own that would wrap under the insignia. */}
          {/* Legend: every rank earned as a row of small insignia, then what it buys you. */}
          {!next && (
            <>
              <div data-earned className="mt-3 flex items-center gap-1.5">
                <span className="sr-only">{text.banner.everyRank}</span>
                {(view.ladder ?? [])
                  .filter((r) => r.key !== view.rank)
                  .map((r) => (
                    <RankMedal key={r.key} rank={r.key ?? null} size="sm" />
                  ))}
              </div>
              <p
                className={`mt-2 text-[15px] font-semibold ${banner ? "rank-banner-strong" : ""}`}
              >
                {text.banner.legendAffords}
              </p>
            </>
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
