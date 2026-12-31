import { ChevronRight, LockKeyholeOpen, TriangleAlert } from "lucide-react";
import type { CSSProperties } from "react";
import { Link } from "react-router";
import { Figures } from "@/components/Figures";
import { FixLinks } from "@/components/FixLinks";
import { picture } from "@/components/pictures";
import { RankBannerArt } from "@/components/RankBannerArt";
import { RankCrest } from "@/components/RankCrest";
import { card } from "@/components/styles";
import { text } from "@/features/home/text";
import { planStepHref } from "@/lib/card-links";
import { usePlan } from "@/lib/plan";
import { capital, type RiskNeed } from "@/lib/rank-text";
import {
  nextRank,
  percentTo,
  rankAccent,
  rankBanners,
  rankLook,
  ranksAtRisk,
  type ProgressView,
  type RankView,
  type RanksView,
  useProjectionClock,
} from "@/lib/ranks";

const focus =
  "focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent";

const bannerFocus =
  "focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-current";

const accentLink = `group inline-flex items-center gap-0.5 rounded text-sm font-semibold text-accent underline decoration-accent-line underline-offset-4 hover:text-accent-dark ${focus}`;

/** The bar's percent for a rank's progress, or null when it has none (or a reason instead). */
function barPercent(rank: RankView): number | null {
  if (rank.lockedReason) return null;
  const p: ProgressView | undefined = rank.progress;
  if (p?.kind === "target") return p.percent ?? null;
  return null;
}

/**
 * Splits a rank's estimated arrival into the main timeline sentence (or "Unlocks with …" /
 * "Not at your current pace") and an optional quieter growth assumption caption.
 */
function paceParts(
  rank: RankView,
  today: Date,
  timeZone: string,
  ladder: RankView[],
  growth?: string,
): { sentence: string | null; growth: string | null } {
  if (rank.unlocksWith) {
    return { sentence: text.ranks.unlocks(rank, ladder), growth: null };
  }
  if (rank.projection === "no_pace") {
    return {
      sentence: text.ranks.projection(rank, today, timeZone, ladder, growth),
      growth: null,
    };
  }
  const phrase = text.ranks.projectionPhrase(rank, today, timeZone);
  if (!phrase) return { sentence: null, growth: null };
  return {
    sentence: capital(text.ranks.atYourPace(phrase)),
    growth: text.ranks.growthNote(rank, growth),
  };
}

/** The rank's own CSS colors for banners and track bars. */
function rankStyle(rank: RankView | undefined): CSSProperties | undefined {
  const banner = rankBanners[rank?.key ?? ""];
  if (!banner) return undefined;
  return {
    "--banner-light": banner.light,
    "--banner-dark": banner.dark,
    "--rank-accent": rankAccent(rank?.key),
  } as CSSProperties;
}

/** The banner background tokens for a rank key. */
function bannerStyle(key: string | undefined): CSSProperties | undefined {
  const banner = rankBanners[key ?? ""];
  return banner
    ? ({
        "--banner-light": banner.light,
        "--banner-dark": banner.dark,
      } as CSSProperties)
    : undefined;
}

const needPictures = {
  fund: picture("umbrella"),
  debts: picture("credit-card"),
  savings: picture("money-bag"),
};

/** What an at-risk rank needs, side by side, each with its amount to go and how far along it is. */
function Needs({
  needs,
  rank,
  stepOne,
}: {
  needs: RiskNeed[];
  rank: string;
  stepOne: boolean;
}) {
  return (
    <>
      <div className="flex flex-wrap items-center justify-between gap-x-4 gap-y-2">
        <p className="text-[15px] font-semibold text-ink">
          {text.ranks.needsLead(needs, rank)}
        </p>
        {stepOne && (
          <Link to={planStepHref(1)} className={accentLink}>
            {text.ranks.stepOne}
            <ChevronRight
              className="size-4 transition-transform group-hover:translate-x-0.5 motion-reduce:transition-none"
              aria-hidden
            />
          </Link>
        )}
      </div>
      <ul className="mt-4 grid gap-3.5 @min-[44rem]:auto-cols-fr @min-[44rem]:grid-flow-col">
        {needs.map((need, index) => {
          const isFirst = index === 0;
          return (
            <li
              key={need.measure}
              className={`flex min-w-0 flex-col rounded-xl border bg-card p-4 ${
                isFirst ? "border-warn/40" : "border-line"
              }`}
            >
              <div className="flex items-start gap-3">
                <img
                  src={needPictures[need.measure]}
                  alt=""
                  className="size-9 shrink-0"
                />
                <div className="min-w-0 flex-1">
                  <div className="flex flex-wrap items-center justify-between gap-x-2 gap-y-1">
                    <p className="text-xs font-medium text-ink/70">
                      {need.label}
                    </p>
                    {isFirst && needs.length > 1 && (
                      <span className="rounded-full border border-warn/40 px-2 py-0.5 text-[11px] leading-none font-semibold text-warn">
                        {text.ranks.firstNeed}
                      </span>
                    )}
                  </div>
                  <p className="mt-0.5 text-base font-bold tracking-tight text-ink tabular-nums">
                    {need.amount}
                  </p>
                </div>
              </div>
              {need.percent != null && (
                <div className="mt-3 flex items-center gap-2.5">
                  <progress
                    className="rank-bar rank-bar-warn h-2 min-w-0 flex-1"
                    max={100}
                    value={need.percent}
                    aria-label={need.label}
                  />
                  <span className="shrink-0 text-xs font-semibold text-ink/75 tabular-nums">
                    {need.percent}%
                  </span>
                </div>
              )}
              <p className="mt-2 text-xs text-ink/70 tabular-nums">
                <Figures text={need.detail} />
              </p>
              {need.basis && (
                <p className="mt-0.5 text-xs text-ink/70">{need.basis}</p>
              )}
            </li>
          );
        })}
      </ul>
    </>
  );
}

/** The horizontal connector leading into rank `rank` from the rank just before it. */
function TrackSegment({
  rank,
  view,
  slipping,
  percent,
}: {
  rank: RankView;
  view: RanksView;
  slipping: ReadonlySet<string>;
  percent: number | null;
}) {
  const isAtRisk = slipping.has(rank.key ?? "");
  const risk = view.atRisk;
  const lineBase =
    "absolute top-[18px] right-1/2 left-[-50%] z-0 -translate-y-1/2 @min-[28rem]:top-[24px]";

  if (isAtRisk) {
    return <span aria-hidden className={`${lineBase} h-[3px] bg-warn/55`} />;
  }
  if (!risk && rank.state === "in_progress" && percent != null) {
    const fill = Math.max(0, Math.min(100, percent));
    return (
      <span
        aria-hidden
        className={`${lineBase} flex items-center @min-[36rem]:pr-[20px] @min-[36rem]:pl-[26px]`}
      >
        <span
          className="rank-own rank-track-bar relative h-1.5 w-full overflow-hidden rounded-full"
          style={rankStyle(rank)}
        >
          {fill > 0 && (
            <span
              className="rank-track-fill absolute inset-y-0 left-0 rounded-full"
              style={{ width: `${fill}%` }}
            />
          )}
        </span>
      </span>
    );
  }
  if (!risk && rank.state === "in_progress") {
    return (
      <span
        aria-hidden
        className={`${lineBase} h-0 border-t-2 border-dashed border-accent-line/70`}
      />
    );
  }
  if (rank.state === "reached" || rank.key === view.rank) {
    return (
      <span
        aria-hidden
        className={`${lineBase} rank-track h-[3px]`}
        style={{ "--rank-accent": rankAccent(view.rank) } as CSSProperties}
      />
    );
  }
  return <span aria-hidden className={`${lineBase} h-0.5 bg-line`} />;
}

/** The full-width band: where you are on the nine ranks and what the next one asks for. */
export function RoadToLegend({ view }: { view: RanksView }) {
  const ladder = view.ladder ?? [];
  const { today, timeZone } = useProjectionClock();
  const currency = view.currency ?? "USD";
  const risk = view.atRisk;
  const current = ladder.find((r) => r.key === view.rank);
  const next = nextRank(view);
  const riskRank = risk ? ladder.find((r) => r.key === risk.rank) : undefined;
  const target = riskRank ?? next;
  const after =
    riskRank || !target ? undefined : ladder[ladder.indexOf(target) + 1];
  const percent = percentTo(view);
  const slipping = ranksAtRisk(view);
  const pausedRank =
    !risk && view.paused
      ? ladder.find((r) => r.key === view.paused?.causeRank)
      : undefined;

  // The link shows only when the rank you're working toward (or recovery) holds step 1 of the route.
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
  const recoveryStepOne =
    riskRank != null &&
    plan.data?.route?.some(
      (section) =>
        section.kind === "rank" &&
        section.recovery &&
        section.steps?.some((step) => step.number === 1),
    );

  const bar = target && !riskRank ? barPercent(target) : null;
  const requirement =
    target && !riskRank ? text.ranks.requirement(target, currency) : "";
  const remaining =
    target && !riskRank && !target.lockedReason
      ? text.ranks.toGo(target, currency)
      : "";
  // An at-risk band leads with the fix to keep the rank, so it shows no date to reach it.
  const pace =
    target && !riskRank
      ? paceParts(target, today, timeZone, ladder, view.growth)
      : { sentence: null, growth: null };
  const fix =
    risk && riskRank
      ? text.ranks.fix(risk, ladder, currency)
      : { text: "", links: [], hasDays: true };
  const needs = risk ? text.ranks.needs(risk, ladder, currency) : [];
  const afterPace = after
    ? paceParts(after, today, timeZone, ladder, view.growth)
    : { sentence: null, growth: null };

  const goalKey = target?.key;
  const hasGoalBanner = Boolean(goalKey && rankBanners[goalKey]);
  const hasTopBanner = Boolean(view.rank && rankBanners[view.rank]);
  const topFreedom = current ? text.ranks.freedom(current) : "";
  const topSaved = current ? text.ranks.savedLine(current, currency) : null;

  return (
    <section
      aria-labelledby="road-to-legend"
      className={`${card} @container p-5 @min-[36rem]:p-6`}
    >
      <div className="flex items-center justify-between gap-4">
        <p className="text-xs font-semibold tracking-wider text-ink/70">
          {text.ranks.eyebrow}
        </p>
        <Link to="/ranks" className={accentLink}>
          {text.ranks.allRanks}
          <ChevronRight
            className="size-4 transition-transform group-hover:translate-x-0.5 motion-reduce:transition-none"
            aria-hidden
          />
        </Link>
      </div>
      <h2
        id="road-to-legend"
        className={`mt-1.5 flex flex-wrap items-center gap-x-2.5 gap-y-1.5 text-2xl font-bold tracking-tight @min-[36rem]:text-3xl ${
          risk && riskRank ? "text-warn" : ""
        }`}
      >
        {risk && riskRank ? (
          <>
            <span className="inline-flex size-7 shrink-0 items-center justify-center rounded-full border border-warn/35 bg-card text-warn @min-[36rem]:size-8">
              <TriangleAlert className="size-4" aria-hidden />
            </span>
            <span>
              {text.ranks.atRiskHeadline(
                riskRank.name ?? "",
                risk.daysLeft ?? 0,
              )}
            </span>
          </>
        ) : (
          <>
            <span>{current?.name ?? text.ranks.unranked}</span>
            {next && (
              <>
                <span className="sr-only"> · </span>
                <span className="inline-flex items-center rounded-full border border-line bg-accent-tint px-2.5 py-0.5 text-xs font-semibold tracking-normal text-ink tabular-nums @min-[36rem]:text-[13px]">
                  {capital(text.ranks.tailFor(view))}
                </span>
              </>
            )}
          </>
        )}
      </h2>

      <ol aria-label={text.ranks.track} className="mt-6 flex">
        {ladder.map((rank, i) => {
          const isYou = rank.key === view.rank;
          const isTarget = rank.key === target?.key;
          const atRisk = risk?.rank === rank.key;
          // Below @min-[48rem] the names would collide, so they stay screen-reader text there and a
          // summary strip sits under the track instead.
          return (
            <li
              key={rank.key}
              className="relative flex min-w-0 flex-1 flex-col items-center gap-1 text-center"
            >
              {i > 0 && (
                <TrackSegment
                  rank={rank}
                  view={view}
                  slipping={slipping}
                  percent={percent}
                />
              )}
              <span
                // Above every connecting line, including the next rank's, which starts at this crest.
                className="relative z-10 grid h-9 place-items-center rounded-full bg-card px-0.5 @min-[28rem]:h-12 @min-[28rem]:px-1"
              >
                <RankCrest
                  rank={rank.key ?? null}
                  size={isYou ? "lg" : "md"}
                  sizeClass={
                    isYou
                      ? "size-9 @min-[28rem]:size-12"
                      : "size-6 @min-[28rem]:size-9"
                  }
                  look={rankLook(rank, ladder)}
                />
              </span>
              <span
                className={`sr-only leading-tight @min-[48rem]:not-sr-only @min-[48rem]:mt-1 @min-[48rem]:text-xs @min-[54rem]:text-[13px] ${
                  isYou || isTarget ? "font-semibold text-ink" : "text-ink/70"
                }`}
              >
                {rank.name}
              </span>
              <span className="sr-only">
                {text.ranks.unlocks(rank, ladder) ??
                  text.ranks.states[rank.state ?? ""]}
              </span>
              {isYou && !atRisk && (
                <span
                  className="rank-banner sr-only rounded-full px-2 py-0.5 text-[11px] leading-none font-semibold @min-[48rem]:not-sr-only @min-[48rem]:inline-flex"
                  style={bannerStyle(rank.key)}
                >
                  {text.ranks.you}
                </span>
              )}
              {atRisk && (
                <>
                  <span className="sr-only">{text.ranks.you}</span>
                  <span className="sr-only items-center gap-1 rounded-full border border-warn/45 bg-card px-2 py-0.5 text-[11px] leading-none font-semibold text-warn @min-[48rem]:not-sr-only @min-[48rem]:inline-flex">
                    <TriangleAlert className="size-3 shrink-0" aria-hidden />
                    {text.ranks.atRisk}
                  </span>
                </>
              )}
              {isTarget && !atRisk && (
                <span
                  className={`sr-only rounded-full border px-2 py-0.5 text-[11px] leading-none font-semibold @min-[48rem]:not-sr-only @min-[48rem]:inline-flex ${
                    percent != null
                      ? "border-line bg-accent-tint text-ink tabular-nums"
                      : "border-line bg-card text-ink/75"
                  }`}
                >
                  {percent != null ? `${percent}%` : text.ranks.states.next}
                </span>
              )}
            </li>
          );
        })}
      </ol>
      <p
        className={`mt-3 flex items-center gap-2 rounded-lg px-3 py-2 text-xs font-medium tabular-nums @min-[48rem]:hidden ${
          risk
            ? "rank-row-warn border border-warn/30 text-warn"
            : "bg-ink/[0.03] text-ink/80"
        }`}
      >
        {risk && <TriangleAlert className="size-3.5 shrink-0" aria-hidden />}
        <span>{text.ranks.youLine(view)}</span>
      </p>

      {pausedRank && view.paused && (
        <p className="mt-4 rounded-xl border border-line bg-ink/[0.025] px-4 py-3 text-sm text-ink/75">
          {text.ranks.paused(
            pausedRank.name ?? "",
            view.paused.clearIn ?? 0,
            view.paused.daysLeft ?? 0,
          )}
        </p>
      )}

      <div
        className={`mt-6 grid gap-4 ${
          after && !riskRank ? "@min-[44rem]:grid-cols-[3fr_2fr]" : ""
        }`}
      >
        {risk && riskRank ? (
          <div className="rank-row-warn rank-row-warn-stripe rounded-xl border border-warn/35 p-5">
            {needs.length > 0 ? (
              <Needs
                needs={needs}
                rank={riskRank.name ?? ""}
                stepOne={Boolean(recoveryStepOne)}
              />
            ) : (
              <>
                <p className="text-[15px] leading-snug font-semibold text-ink">
                  {fix.text}
                  {!fix.hasDays && (
                    <>
                      {" · "}
                      {text.ranks.daysToRecover(risk.daysLeft ?? 0)}
                    </>
                  )}
                </p>
                <FixLinks links={fix.links} />
                {recoveryStepOne && fix.links.length === 0 && (
                  <div className="mt-3">
                    <Link to={planStepHref(1)} className={accentLink}>
                      {text.ranks.stepOne}
                      <ChevronRight
                        className="size-4 transition-transform group-hover:translate-x-0.5 motion-reduce:transition-none"
                        aria-hidden
                      />
                    </Link>
                  </div>
                )}
              </>
            )}
          </div>
        ) : target ? (
          <>
            <div
              className={`relative isolate flex flex-col justify-between gap-4 overflow-hidden rounded-xl p-5 ${
                hasGoalBanner ? "rank-banner" : "bg-accent-tint"
              }`}
              style={bannerStyle(goalKey)}
            >
              <RankBannerArt rank={goalKey} />
              <div>
                <div className="flex items-start justify-between gap-4">
                  <div className="flex min-w-0 items-start gap-3">
                    <RankCrest
                      rank={target.key ?? null}
                      size="md"
                      look={rankLook(target, ladder)}
                    />
                    <div className="min-w-0">
                      <p className="rank-banner-soft text-xs font-semibold">
                        {text.ranks.reachHeading(target.name ?? "")}
                      </p>
                      <p className="rank-banner-text mt-0.5 text-[15px] leading-snug font-medium">
                        <Figures
                          text={capital(text.ranks.goal(target, currency))}
                          strongClassName="font-semibold rank-banner-strong"
                        />
                      </p>
                    </div>
                  </div>
                  {bar != null && (
                    <span className="rank-banner-strong shrink-0 text-2xl font-bold tracking-tight tabular-nums">
                      {bar}%
                    </span>
                  )}
                </div>
                {bar != null && (
                  <progress
                    className={`rank-bar mt-4 h-2.5 w-full ${
                      hasGoalBanner ? "rank-bar-on-banner" : ""
                    }`}
                    max={100}
                    value={bar}
                    aria-label={text.ranks.progressLabel(target.name ?? "")}
                  />
                )}
                {requirement && (
                  <div className="mt-2.5 flex flex-wrap items-baseline justify-between gap-x-4 gap-y-1 text-sm tabular-nums">
                    <span className="rank-banner-text">
                      <Figures
                        text={requirement}
                        strongClassName="font-semibold rank-banner-strong"
                      />
                    </span>
                    {remaining && (
                      <span className="rank-banner-strong shrink-0 font-semibold">
                        {remaining}
                      </span>
                    )}
                  </div>
                )}
              </div>
              {(pace.sentence || stepOne) && (
                <div className="flex flex-wrap items-center justify-between gap-x-4 gap-y-2 border-t border-current/10 pt-3">
                  <div className="min-w-0">
                    {pace.sentence && (
                      <p className="rank-banner-text text-sm">
                        <Figures
                          text={pace.sentence}
                          strongClassName="font-semibold rank-banner-strong"
                        />
                      </p>
                    )}
                    {pace.growth && (
                      <p className="rank-banner-soft mt-0.5 text-xs">
                        {capital(pace.growth)}
                      </p>
                    )}
                  </div>
                  {stepOne && (
                    <Link
                      to={planStepHref(1)}
                      className={`group inline-flex shrink-0 items-center gap-1 rounded-lg bg-current/[0.08] px-3 py-1.5 text-sm font-semibold hover:bg-current/[0.14] ${bannerFocus}`}
                    >
                      {text.ranks.stepOne}
                      <ChevronRight
                        className="size-4 transition-transform group-hover:translate-x-0.5 motion-reduce:transition-none"
                        aria-hidden
                      />
                    </Link>
                  )}
                </div>
              )}
            </div>
            {after && (
              <div className="flex flex-col justify-between gap-3 rounded-xl border border-line bg-ink/[0.02] p-5">
                <div className="flex items-start gap-3">
                  <RankCrest
                    rank={after.key ?? null}
                    size="sm"
                    look={rankLook(after, ladder)}
                  />
                  <div className="min-w-0">
                    <p className="text-xs font-semibold text-ink/70">
                      {text.ranks.afterThat(after.name ?? "")}
                    </p>
                    <p className="mt-1 text-[15px] leading-snug text-ink/85">
                      <Figures
                        text={capital(text.ranks.goal(after, currency))}
                      />
                    </p>
                  </div>
                </div>
                {after.unlocksWith && afterPace.sentence ? (
                  <p className="flex items-center gap-1.5 border-t border-line/70 pt-3 text-sm font-medium text-ink/75">
                    <LockKeyholeOpen
                      className="size-3.5 shrink-0 text-ink/70"
                      aria-hidden
                    />
                    <span>{afterPace.sentence}</span>
                  </p>
                ) : (
                  afterPace.sentence && (
                    <div className="border-t border-line/70 pt-3">
                      <p className="text-sm text-ink/70">
                        <Figures text={afterPace.sentence} />
                      </p>
                      {afterPace.growth && (
                        <p className="mt-0.5 text-xs text-ink/70">
                          {capital(afterPace.growth)}
                        </p>
                      )}
                    </div>
                  )
                )}
              </div>
            )}
          </>
        ) : (
          <div
            className={`relative isolate overflow-hidden rounded-xl p-5 ${
              hasTopBanner ? "rank-banner" : "bg-accent-tint"
            }`}
            style={bannerStyle(view.rank)}
          >
            <RankBannerArt rank={view.rank} />
            <div className="flex items-start gap-3.5">
              <RankCrest rank={view.rank ?? null} size="lg" look="filled" />
              <div className="min-w-0">
                <p className="rank-banner-soft text-xs font-semibold">
                  {text.ranks.topRank}
                </p>
                {topFreedom && (
                  <p className="rank-banner-strong mt-1 text-base leading-snug font-semibold">
                    {topFreedom}
                  </p>
                )}
                {topSaved && (
                  <p className="rank-banner-text mt-1.5 text-sm tabular-nums">
                    <Figures
                      text={topSaved}
                      strongClassName="font-semibold rank-banner-strong"
                    />
                  </p>
                )}
              </div>
            </div>
          </div>
        )}
      </div>
    </section>
  );
}
