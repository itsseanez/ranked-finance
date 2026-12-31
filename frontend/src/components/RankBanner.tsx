import type { CSSProperties, ReactNode } from "react";
import { ChevronRight } from "lucide-react";
import { Link } from "react-router";
import { Figures } from "@/components/Figures";
import { RankBannerArt } from "@/components/RankBannerArt";
import { RankCrest } from "@/components/RankCrest";
import { rankBannerText as text } from "@/components/rank-banner-text";
import { atRiskRarity } from "@/lib/at-risk-rarity";
import {
  depthFor,
  groupLabel,
  rarityAmount,
  rankShareFor,
  type PeersView,
} from "@/lib/peers";
import { peersText } from "@/lib/peers-text";
import { rankName } from "@/lib/plan-text";
import {
  achieved,
  freedom,
  rankText,
  savedAmount,
  savedLine,
} from "@/lib/rank-text";
import {
  nextRank,
  percentTo,
  rankBanners,
  belowOwnBar,
  fallsTo,
  type RanksView,
} from "@/lib/ranks";

/**
 * The rank band, in the color theme's colors, or the held rank's own when the theme is "Your rank"
 * (black with none): the held rank, how rare it is
 * among households like this one (SCF), and how far along the next rank is. Without a share
 * (Canada, Iron, no rank, or still loading) it shows the rank and progress alone. Ranks and How
 * you compare show the same one.
 */
export function RankBanner({
  view,
  peers,
  to,
  children,
}: {
  view: RanksView;
  peers: PeersView | undefined;
  /** Links the rank's name to a page, where the banner isn't on that page itself. */
  to?: string;
  /** A row under everything else. */
  children?: ReactNode;
}) {
  const current = (view.ladder ?? []).find((r) => r.key === view.rank);
  const name =
    current?.name ?? (view.rank ? rankName(view.rank, []) : text.unranked);
  const next = nextRank(view);
  const percent = percentTo(view);
  const currency = view.currency ?? "USD";
  const usable = peers?.usOnly ? undefined : peers;
  // At risk, the figures are about the rank you'd fall to, never the one you may not keep.
  const falling = fallsTo(view);
  const measured = view.atRisk ? falling : current;
  const measuredName = falling ? peersText.orHigher(falling.name ?? "") : name;
  const share = rankShareFor(usable, measured?.key);
  // Your own number first where the rank is savings ("You've saved $X, 25 years of your
  // expenses."), then how many did the same; otherwise what holding the rank means.
  const saved =
    (measured && savedLine(measured, currency)) ||
    (current ? savedLine(current, currency) : null);
  // Where the rank is savings, how rare your own amount is comes first, then the floored share.
  const amount = measured ? savedAmount(measured) : null;
  const depth =
    amount && !view.atRisk
      ? depthFor(usable, measured?.key, amount)
      : undefined;
  const atRisk = atRiskRarity(view, usable);
  const rarityOf = () => {
    if (!measured) return null;
    if (atRisk) return atRisk.line;
    if (depth)
      return peersText.rarityDepth(
        rarityAmount(depth.share, depth.fewer),
        groupLabel(depth.group),
        measuredName,
        depth.step,
        depth.unit,
      );
    if (!share) return null;
    const rare = rarityAmount(share.share);
    const group = groupLabel(share.group);
    if (falling || belowOwnBar(measured))
      return peersText.rarityHolds(rare, group, measuredName);
    return saved
      ? peersText.rarityDone(rare, group)
      : peersText.rarity(rare, group, achieved(measured, currency));
  };
  const peersLine = rarityOf();
  const capitalize = (line: string) =>
    line.replace(/^./, (c) => c.toUpperCase());
  const rare = peersLine
    ? saved
      ? `${saved} ${capitalize(peersLine)}.`
      : peersLine
    : saved;
  // Not while the rank is at risk: the promise isn't safe, and the at-risk card has the fix.
  const freed = current && !view.atRisk ? freedom(current) : "";
  const banner = view.rank ? rankBanners[view.rank] : undefined;
  const detail = next ? rankText.requirement(next, currency) : "";
  return (
    <section
      aria-label={peersLine ? text.howRare : text.yourRank}
      // rank-banner in theme.css picks the theme's colors or these, the held rank's ( a pale tint with dark text in light
      // mode, a deep tone with white text in dark mode); with no rank it is black in both.
      className={`flex flex-wrap items-center gap-x-8 gap-y-5 rounded-2xl p-6 ${banner ? "rank-banner relative isolate overflow-hidden" : "bg-accent-deep text-white"}`}
      style={
        banner
          ? ({
              "--banner-light": banner.light,
              "--banner-dark": banner.dark,
            } as CSSProperties)
          : undefined
      }
    >
      <RankBannerArt rank={view.rank} />
      <div
        className={`flex min-w-0 items-center gap-4 ${next ? "flex-[3_1_22rem]" : "flex-1"}`}
      >
        <RankCrest rank={view.rank ?? null} size="xl" />
        <div className="min-w-0">
          <p
            className={`text-xs font-semibold tracking-wider uppercase ${banner ? "rank-banner-soft" : "text-white/80"}`}
          >
            {peersLine ? text.howRare : text.yourRank}
          </p>
          <p className="text-3xl font-bold">
            {to ? (
              <Link
                to={to}
                className="group inline-flex items-center gap-1 rounded-md focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-current"
              >
                {name}
                <ChevronRight
                  aria-hidden
                  className="size-5 opacity-60 transition-transform group-hover:translate-x-0.5 motion-reduce:transition-none"
                />
              </Link>
            ) : (
              name
            )}
          </p>
          {rare && (
            <p
              className={`mt-1 max-w-2xl text-[17px] ${banner ? "rank-banner-text" : "text-white/90"}`}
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
              className={`mt-2 max-w-2xl text-[15px] font-semibold ${banner ? "rank-banner-strong" : ""}`}
            >
              {freed}
            </p>
          )}
        </div>
      </div>
      {next && (
        <div className="min-w-[min(100%,16rem)] flex-[2_1_16rem]">
          <>
            <div className="flex justify-between gap-4">
              <p className="text-[15px] font-semibold">
                {text.nextGoal(next.name ?? "", rankText.goal(next, currency))}
              </p>
              {percent != null && (
                <p className="font-semibold tabular-nums">{percent}%</p>
              )}
            </div>
            {percent != null && (
              <progress
                className={`rank-bar mt-2 h-2 w-full ${banner ? "rank-bar-on-banner" : "rank-bar-on-accent"}`}
                max={100}
                value={percent}
                aria-label={text.progress(next.name ?? "")}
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
      {children}
    </section>
  );
}
