import { ChevronRight } from "lucide-react";
import type { CSSProperties } from "react";
import { Link } from "react-router";
import { planStepHref } from "@/lib/card-links";
import { FixLinks } from "@/components/FixLinks";
import { picture } from "@/components/pictures";
import { RankBannerArt } from "@/components/RankBannerArt";
import { RankCrest } from "@/components/RankCrest";
import { text } from "@/features/home/text";
import { usePlan } from "@/lib/plan";
import {
  nextRank,
  percentTo,
  rankAccent,
  rankBanners,
  type ProgressView,
  type RankView,
  type RanksView,
  useProjectionClock,
} from "@/lib/ranks";
import type { RiskNeed } from "@/lib/rank-text";
import { card } from "@/components/styles";

const focus =
  "focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent";

/** The bar's percent for a rank's progress, or null when it has none (or a reason instead). */
function barPercent(rank: RankView): number | null {
  if (rank.lockedReason) return null;
  const p: ProgressView | undefined = rank.progress;
  if (p?.kind === "target") return p.percent ?? null;
  return null;
}

/**
 * When the target rank would be reached, to follow its requirement line. After a requirement it
 * reads "around Jan 20 on current pace"; with no requirement (Platinum shows its parts instead) it is
 * the Ladder's sentence, "Around Jan 20". Diamond and up name the growth they assume, as the Ladder
 * does, and no pace says "Not at your current pace".
 */
function paceLine(
  target: RankView,
  requirement: string,
  today: Date,
  timeZone: string,
  ladder: RankView[],
  growth?: string,
): string {
  if (target.projection === "no_pace" || target.unlocksWith || !requirement) {
    const sentence = text.ranks.projection(
      target,
      today,
      timeZone,
      ladder,
      growth,
    );
    if (!sentence) return "";
    return requirement ? `· ${sentence}` : sentence;
  }
  const phrase = text.ranks.projectionPhrase(target, today, timeZone);
  if (!phrase) return "";
  const note = text.ranks.growthNote(target, growth);
  return [text.ranks.atYourPace(phrase), note].filter(Boolean).join(" · ");
}

const needPictures = {
  fund: picture("umbrella"),
  debts: picture("credit-card"),
  savings: picture("money-bag"),
};

/** What an at-risk rank needs, side by side, each with its amount to go and how far along it is. */
function Needs({ needs, rank }: { needs: RiskNeed[]; rank: string }) {
  return (
    <>
      <p className="text-[15px] font-semibold">
        {text.ranks.needsLead(needs, rank)}
      </p>
      <ul className="mt-4 grid gap-x-8 gap-y-5 @min-[44rem]:auto-cols-fr @min-[44rem]:grid-flow-col">
        {needs.map((need) => (
          <li key={need.measure} className="flex min-w-0 gap-3">
            <img
              src={needPictures[need.measure]}
              alt=""
              className="size-9 shrink-0"
            />
            <div className="min-w-0 flex-1">
              <p className="rank-banner-soft text-sm">{need.label}</p>
              <p className="font-semibold tabular-nums">{need.amount}</p>
              {need.percent != null && (
                <progress
                  className="rank-bar rank-bar-on-banner mt-2 h-1.5 w-full"
                  max={100}
                  value={need.percent}
                  aria-label={need.label}
                />
              )}
              <p className="rank-banner-soft mt-1 text-sm tabular-nums">
                {need.detail}
              </p>
              {need.basis && (
                <p className="rank-banner-soft text-sm">{need.basis}</p>
              )}
            </div>
          </li>
        ))}
      </ul>
    </>
  );
}

/** The full-width band: where you are on the nine ranks and what the next one asks for. */
export function RoadToLegend({ view }: { view: RanksView }) {
  const ladder = view.ladder ?? [];
  const { today, timeZone } = useProjectionClock();
  const currency = view.currency ?? "USD";
  const risk = view.atRisk;
  const riskRank = risk ? ladder.find((r) => r.key === risk.rank) : undefined;
  const target = riskRank ?? nextRank(view);
  const after =
    riskRank || !target ? undefined : ladder[ladder.indexOf(target) + 1];
  const percent = percentTo(view);
  // The link shows only when the rank you're working toward holds step 1 of the route.
  const plan = usePlan();
  const stepOne =
    !riskRank &&
    target != null &&
    plan.data?.route?.some(
      (section) =>
        section.kind === "rank" &&
        section.rank === target.key &&
        section.steps?.some((step) => step.number === 1),
    );

  const headline =
    risk && riskRank
      ? text.ranks.atRiskHeadline(riskRank.name ?? "", risk.daysLeft ?? 0)
      : text.ranks.headlineFor(view);
  const bar = target ? barPercent(target) : null;
  const requirement = target ? text.ranks.requirement(target, currency) : "";
  // An at-risk band leads with the fix to keep the rank, so it shows no date to reach it.
  const pace =
    target && !riskRank
      ? paceLine(target, requirement, today, timeZone, ladder, view.growth)
      : "";
  const detail = [requirement, pace].filter(Boolean).join(" ");
  const fix =
    risk && riskRank
      ? text.ranks.fix(risk, ladder, currency)
      : { text: "", links: [], hasDays: true };
  const needs = risk ? text.ranks.needs(risk, ladder, currency) : [];
  const afterLine = after
    ? text.ranks.projection(after, today, timeZone, ladder, view.growth)
    : null;

  // The track, the "You" pill, and the goal box follow the color theme (theme.css). These are the
  // ranks' own colors, which show when the theme is "Your rank".
  const bannerStyle = (key: string | undefined) => {
    const banner = rankBanners[key ?? ""];
    return banner
      ? ({
          "--banner-light": banner.light,
          "--banner-dark": banner.dark,
        } as CSSProperties)
      : undefined;
  };
  const goalKey = target?.key;

  return (
    <section aria-labelledby="road-to-legend" className={`${card} p-6`}>
      <div className="flex items-start justify-between gap-4">
        <p className="text-xs font-semibold tracking-wider text-accent">
          {text.ranks.eyebrow}
        </p>
        <Link
          to="/ranks"
          className={`inline-flex items-center text-sm font-semibold text-accent hover:text-accent-dark ${focus}`}
        >
          {text.ranks.allRanks}
          <ChevronRight className="size-4" aria-hidden />
        </Link>
      </div>
      <h2
        id="road-to-legend"
        className={`mt-1 text-3xl font-bold tracking-tight ${risk ? "text-warn" : ""}`}
      >
        {headline}
      </h2>

      <ol aria-label={text.ranks.track} className="mt-6 flex">
        {ladder.map((rank, i) => {
          const isYou = rank.key === view.rank;
          const isTarget = rank.key === target?.key;
          const reached = rank.state === "reached";
          const atRisk = risk?.rank === rank.key;
          // Below md the names would collide, so they are screen-reader text there and one line
          // of words sits under the track instead.
          return (
            <li
              key={rank.key}
              className="relative flex min-w-0 flex-1 flex-col items-center gap-1 text-center"
            >
              {i > 0 && (
                <span
                  aria-hidden
                  className={`absolute top-[23px] right-1/2 left-[-50%] z-0 h-0.5 ${reached || isYou ? "rank-track" : "bg-line"}`}
                  style={
                    { "--rank-accent": rankAccent(view.rank) } as CSSProperties
                  }
                />
              )}
              <span
                // Above every connecting line, including the next rank's, which starts at this crest.
                className="relative z-10 grid h-12 place-items-center bg-card"
              >
                <RankCrest
                  rank={rank.key ?? null}
                  size={isYou ? "lg" : "md"}
                  earned={reached || Boolean(rank.unlocksWith)}
                />
              </span>
              <span
                className={`sr-only md:not-sr-only md:text-[13px] ${isYou ? "font-semibold" : "text-ink/70"}`}
              >
                {rank.name}
              </span>
              <span className="sr-only">
                {text.ranks.unlocks(rank, ladder) ??
                  text.ranks.states[rank.state ?? ""]}
              </span>
              {isYou && !atRisk && (
                <span
                  className="rank-banner sr-only rounded-full px-2 py-0.5 text-xs font-semibold md:not-sr-only"
                  style={bannerStyle(rank.key)}
                >
                  {text.ranks.you}
                </span>
              )}
              {atRisk && (
                <>
                  <span className="sr-only">{text.ranks.you}</span>
                  <span className="sr-only text-xs font-semibold text-warn md:not-sr-only">
                    {text.ranks.atRisk}
                  </span>
                </>
              )}
              {isTarget && !atRisk && percent != null && (
                <span className="sr-only text-xs font-semibold text-ink/70 md:not-sr-only">
                  {percent}%
                </span>
              )}
            </li>
          );
        })}
      </ol>
      <p
        className={`mt-3 text-sm font-medium md:hidden ${risk ? "text-warn" : ""}`}
      >
        {text.ranks.youLine(view)}
      </p>

      <div
        className={`mt-6 grid gap-4 ${after ? "@min-[44rem]:grid-cols-[3fr_2fr]" : ""}`}
      >
        <div
          className={`relative isolate overflow-hidden rounded-xl p-4 ${goalKey && rankBanners[goalKey] ? "rank-banner" : "bg-accent-tint"}`}
          style={bannerStyle(goalKey)}
        >
          <RankBannerArt rank={goalKey} />
          {riskRank && needs.length > 0 ? (
            <Needs needs={needs} rank={riskRank.name ?? ""} />
          ) : target ? (
            <>
              <p className="text-[15px]">
                {risk && riskRank ? (
                  <>
                    <span className="font-semibold">{fix.text}</span>
                    {!fix.hasDays && (
                      <>
                        {" · "}
                        {text.ranks.daysToRecover(risk.daysLeft ?? 0)}
                      </>
                    )}
                  </>
                ) : (
                  <>
                    <span className="font-semibold">
                      {text.ranks.reachLabel(target.name ?? "")}
                    </span>{" "}
                    {text.ranks.goal(target, currency)}
                  </>
                )}
              </p>
              <FixLinks links={fix.links} />
              {bar != null && (
                <progress
                  className={`rank-bar mt-2 h-2 w-full ${goalKey && rankBanners[goalKey] ? "rank-bar-on-banner" : ""}`}
                  max={100}
                  value={bar}
                  aria-label={text.ranks.progressLabel(target.name ?? "")}
                />
              )}
              {detail && (
                <p className="rank-banner-soft mt-2 text-sm">{detail}</p>
              )}
              {stepOne && (
                <Link
                  to={planStepHref(1)}
                  className={`mt-2 inline-flex items-center text-sm font-semibold text-accent hover:text-accent-dark ${focus}`}
                >
                  {text.ranks.stepOne}
                  <ChevronRight className="size-4" aria-hidden />
                </Link>
              )}
            </>
          ) : (
            <p className="text-[15px] font-semibold">{text.ranks.topRank}</p>
          )}
        </div>
        {after && (
          <div className="rounded-xl border border-line p-4">
            <p className="text-xs font-semibold text-ink/70">
              {text.ranks.afterThat(after.name ?? "")}
            </p>
            <p className="mt-1 text-[15px]">
              {text.ranks
                .goal(after, currency)
                .replace(/^./, (c) => c.toUpperCase())}
            </p>
            {afterLine && (
              <p className="mt-1 text-sm text-ink/70">{afterLine}</p>
            )}
          </div>
        )}
      </div>
    </section>
  );
}
