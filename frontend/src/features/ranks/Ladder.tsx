import type { CSSProperties, ReactNode } from "react";
import {
  ArrowUp,
  Check,
  LockKeyhole,
  LockKeyholeOpen,
  TrendingUp,
  TriangleAlert,
  type LucideIcon,
} from "lucide-react";
import { Figures } from "@/components/Figures";
import { accentButton, badge, card } from "@/components/styles";
import { Link } from "react-router";
import { FixLinks } from "@/components/FixLinks";
import { RankCrest } from "@/components/RankCrest";
import { text } from "@/features/ranks/text";
import { rankText } from "@/lib/rank-text";
import { messageFor } from "@/lib/errors";
import { useCanEdit } from "@/lib/can-edit";
import {
  groupLabel,
  rankShareSurvey,
  rankShareFor,
  sharePercent,
  type PeersView,
} from "@/lib/peers";
import {
  belowOwnBar,
  rankAccent,
  rankBanners,
  rankLook,
  ranksAtRisk,
  type RankView,
  type RanksView,
  useAnswerNoHome,
  useProjectionClock,
} from "@/lib/ranks";

/** The percent for a rank with a single target, or null (debts left, two parts, or a reason). */
function percentOf(rank: RankView): number | null {
  if (rank.lockedReason) return null;
  const p = rank.progress;
  return p?.kind === "target" && p.percent != null ? p.percent : null;
}

/** The at-risk banner: it leads with the fix, a link for each account to reconnect. */
function AtRiskBanner({ view }: { view: RanksView }) {
  const risk = view.atRisk;
  const rank = (view.ladder ?? []).find((r) => r.key === risk?.rank);
  if (!risk || !rank) return null;
  const fix = text.atRisk.fix(risk, view.ladder ?? [], view.currency ?? "USD");
  return (
    <output className="rank-row-warn flex items-start gap-3 border-b border-warn/30 px-4 py-4 @min-[28rem]:px-5">
      <span className="mt-0.5 inline-flex size-8 shrink-0 items-center justify-center rounded-full border border-warn/30 bg-card text-warn">
        <TriangleAlert className="size-4" aria-hidden />
      </span>
      <div className="min-w-0 flex-1">
        <p className="text-sm font-semibold text-warn">
          {text.atRisk.headline(rank.name ?? "")}
        </p>
        <p className="mt-1 text-[15px] leading-snug">
          <span className="font-semibold">{fix.text}</span>
          {!fix.hasDays && (
            <>
              {" · "}
              {text.atRisk.daysToRecover(risk.daysLeft ?? 0)}
            </>
          )}
        </p>
        <FixLinks links={fix.links} />
      </div>
    </output>
  );
}

/**
 * A quiet note, not a warning: the rule slipped earlier, is met today, and its countdown is paused
 * until it has been met long enough to clear.
 */
function PausedNote({ view }: { view: RanksView }) {
  const paused = view.paused;
  // Name the rule counting down (the cause), not the held rank above it.
  const rank = (view.ladder ?? []).find((r) => r.key === paused?.causeRank);
  if (!paused || !rank) return null;
  return (
    <p className="border-b border-line bg-ink/[0.025] px-4 py-3.5 text-sm text-ink/75 @min-[28rem]:px-5">
      {text.paused(rank.name ?? "", paused.clearIn ?? 0, paused.daysLeft ?? 0)}
    </p>
  );
}

/** The button that tells Legend the user owns no home. Shows why it failed, if it does. */
function NoHomeButton() {
  const answer = useAnswerNoHome();
  // Answering changes the household's rank inputs, so a guest doesn't get the button.
  if (!useCanEdit()) return null;
  return (
    <>
      <button
        type="button"
        className={accentButton}
        disabled={answer.isPending}
        onClick={() => answer.mutate()}
      >
        {text.noHomeLabel}
      </button>
      {answer.isError && (
        <p role="alert" className="basis-full text-sm text-debt">
          {messageFor(answer.error)}
        </p>
      )}
    </>
  );
}

/** A rank's hint, with a link to the account to fix and, for the home question, the "no home" button. */
function Hint({ rank }: { rank: RankView }) {
  const hint = text.hint(rank);
  if (!hint) return null;
  return (
    <div className="rank-row-warn rounded-xl border border-warn/30 p-3.5 text-sm">
      <div className="flex items-start gap-2.5">
        <TriangleAlert
          className="mt-0.5 size-4 shrink-0 text-warn"
          aria-hidden
        />
        <div className="min-w-0 flex-1">
          <p className="font-medium text-warn">{hint.text}</p>
          <div className="mt-2.5 flex flex-wrap items-center gap-2">
            {rank.hintAccountId && (
              <Link
                to={`/accounts/${rank.hintAccountId}`}
                className={accentButton}
              >
                {hint.linkLabel}
              </Link>
            )}
            {hint.offersNoHome && <NoHomeButton />}
          </div>
        </div>
      </div>
    </div>
  );
}

type Tone = "gain" | "warn" | "accent" | "quiet";
const tones: Record<Tone, string> = {
  gain: "border-gain/30 bg-gain/[0.08] text-gain-strong",
  warn: "border-warn/45 bg-card text-warn",
  accent: "border-accent/25 bg-card text-accent",
  quiet: "border-line bg-ink/[0.03] text-ink/70",
};

/** A row's status, always an icon with its words, in one pill shape. */
function StatusPill({
  icon: Icon,
  tone,
  children,
}: {
  icon: LucideIcon;
  tone: Tone;
  children: string;
}) {
  return (
    <span className={`${badge} shrink-0 whitespace-nowrap ${tones[tone]}`}>
      <Icon className="size-3.5" aria-hidden />
      {children}
    </span>
  );
}

function Status({
  rank,
  ladder,
  atRisk,
}: {
  rank: RankView;
  ladder: RankView[];
  atRisk: boolean;
}) {
  const { states } = text.ladder;
  // Met on its own but waiting on a lower rank: an open lock and what unlocks it, not "Locked". A
  // held rank at risk reads the same when only a lower rank slipped.
  const unlocks = text.ladder.unlocks(rank, ladder);
  if (unlocks)
    return (
      <StatusPill icon={LockKeyholeOpen} tone="quiet">
        {unlocks}
      </StatusPill>
    );
  if (atRisk)
    return (
      <StatusPill icon={TriangleAlert} tone="warn">
        {text.ladder.atRisk}
      </StatusPill>
    );
  switch (rank.state) {
    case "reached":
      return (
        <StatusPill icon={Check} tone="gain">
          {states.reached}
        </StatusPill>
      );
    case "in_progress":
      return (
        <StatusPill icon={TrendingUp} tone="accent">
          {text.ladder.inProgress}
        </StatusPill>
      );
    case "next":
      return (
        <StatusPill icon={ArrowUp} tone="quiet">
          {states.next}
        </StatusPill>
      );
    default:
      // A lock icon in a quiet circle aligned with the pill height; the word stays for screen readers.
      return (
        <span className="inline-flex size-6 shrink-0 items-center justify-center rounded-full border border-line bg-ink/[0.03] text-ink/60">
          <LockKeyhole className="size-3.5" aria-hidden />
          <span className="sr-only">{states.locked}</span>
        </span>
      );
  }
}

/** A rank's colors for its badge and its bar: the banner's two tones and the rank's own accent. */
function rankStyle(rank: RankView): CSSProperties | undefined {
  const banner = rankBanners[rank.key ?? ""];
  return (
    banner &&
    ({
      "--banner-light": banner.light,
      "--banner-dark": banner.dark,
      "--rank-accent": rankAccent(rank.key),
    } as CSSProperties)
  );
}

type Edge =
  | { kind: "climbed" }
  | { kind: "climbing" }
  | { kind: "progress"; percent: number; target: RankView }
  | { kind: "at_risk" }
  | { kind: "locked" };

/** The vertical ladder segment between an upper rank and the rank directly below it. */
function edgeBetween(
  upper: RankView,
  lower: RankView,
  atRisk: ReadonlySet<string>,
): Edge {
  const upperSlipping = atRisk.has(upper.key ?? "");
  const lowerSlipping = atRisk.has(lower.key ?? "");
  const percent = percentOf(upper);
  if (upper.state === "in_progress") {
    return percent != null
      ? { kind: "progress", percent, target: upper }
      : { kind: "climbing" };
  }
  if (upperSlipping) {
    return belowOwnBar(upper) && percent != null
      ? { kind: "progress", percent, target: upper }
      : { kind: "at_risk" };
  }
  if (upper.state === "reached" && lower.state === "reached" && !lowerSlipping)
    return { kind: "climbed" };
  return { kind: "locked" };
}

/**
 * The bottom stub (above the lower crest) is about 8% of the full bar between two crests, so
 * splitting the fill at 8% keeps the visible fill height proportional across the row boundary.
 */
const STUB_SHARE = 8;

function spineFillPercent(percent: number, position: "top" | "bottom"): number {
  const clamped = Math.max(0, Math.min(100, percent));
  if (position === "top") {
    return Math.min(100, (clamped / STUB_SHARE) * 100);
  }
  return Math.max(0, ((clamped - STUB_SHARE) / (100 - STUB_SHARE)) * 100);
}

/** Half of a vertical connector between two adjacent crests; matching halves join at the row border. */
function SpineSegment({
  edge,
  position,
  heldRank,
}: {
  edge: Edge;
  position: "top" | "bottom";
  heldRank: string | null | undefined;
}) {
  // Bottom half extends 1px further to bridge the row's bottom border cleanly.
  const placement =
    position === "top"
      ? "-mt-4 mb-1.5 h-2.5 @min-[28rem]:-mt-5 @min-[28rem]:h-3.5"
      : "relative z-10 mt-1.5 -mb-[calc(1rem+1px)] min-h-2.5 flex-1 @min-[28rem]:-mb-[calc(1.25rem+1px)] @min-[28rem]:min-h-3.5";
  const cap = position === "top" ? "rounded-b-full" : "rounded-t-full";
  if (edge.kind === "progress") {
    const fill = spineFillPercent(edge.percent, position);
    return (
      <span
        aria-hidden
        className={`rank-own rank-spine-track relative overflow-hidden ${placement} ${cap} w-1.5`}
        style={rankStyle(edge.target)}
      >
        {fill > 0 && (
          <span
            className={`rank-spine-fill absolute inset-x-0 bottom-0 ${
              position === "bottom" || fill < 100 ? "rounded-t-full" : ""
            }`}
            style={{ height: `${fill}%` }}
          />
        )}
      </span>
    );
  }
  if (edge.kind === "climbing") {
    return (
      <span
        aria-hidden
        className={`${placement} w-0 border-l-2 border-dashed border-accent-line/65`}
      />
    );
  }
  const fill =
    edge.kind === "climbed"
      ? "rank-track"
      : edge.kind === "at_risk"
        ? "bg-warn/45"
        : "bg-line";
  return (
    <span
      aria-hidden
      className={`${placement} ${cap} w-0.5 ${fill}`}
      style={
        edge.kind === "climbed"
          ? ({ "--rank-accent": rankAccent(heldRank) } as CSSProperties)
          : undefined
      }
    />
  );
}

/** Where you stand on the rank's own rule: the bar with its percent, then the amounts under it. */
function ProgressSection({
  rank,
  currency,
  regaining,
}: {
  rank: RankView;
  currency: string;
  regaining: boolean;
}) {
  const percent = percentOf(rank);
  const standing = text.ladder.standing(rank, currency);
  const toGo = text.ladder.toGo(rank, currency);
  if (percent == null && !standing) return null;
  return (
    <div
      className={`flex flex-col gap-2 rounded-xl border bg-card p-3.5 ${
        regaining ? "border-warn/30" : "border-line/90"
      }`}
    >
      {percent != null && (
        <div className="flex items-center gap-3">
          <progress
            className="rank-bar rank-bar-own h-2.5 min-w-0 flex-1"
            max={100}
            value={percent}
            aria-label={text.ladder.progressLabel(rank.name ?? "")}
          />
          <span className="min-w-11 shrink-0 text-right text-[15px] font-semibold tabular-nums">
            {text.ladder.percent(percent)}
          </span>
        </div>
      )}
      {(standing || toGo) && (
        <p className="flex flex-wrap items-baseline justify-between gap-x-4 gap-y-1 text-sm text-ink/70 tabular-nums">
          <span>
            <Figures text={standing} />
          </span>
          {toGo && (
            <span className="shrink-0">
              <Figures text={toGo} />
            </span>
          )}
        </p>
      )}
    </div>
  );
}

/** One labelled fact about a rank. */
function Fact({
  label,
  wide,
  children,
}: {
  label: string;
  wide?: boolean;
  children: ReactNode;
}) {
  return (
    <div className={wide ? "@min-[30rem]:col-span-2" : ""}>
      <dt className="text-xs font-medium text-ink/70">{label}</dt>
      <dd className="mt-0.5 text-sm leading-relaxed text-ink/85">{children}</dd>
    </div>
  );
}

/**
 * One rank, in sections: what it is and its status, where you stand on it (while you're working on
 * it or getting it back), then its facts, each under its own label.
 */
function RankRow({
  rank,
  view,
  slipping,
  peers,
  topEdge,
  bottomEdge,
}: {
  rank: RankView;
  view: RanksView;
  slipping: boolean;
  peers: PeersView | undefined;
  topEdge: Edge | null;
  bottomEdge: Edge | null;
}) {
  const { today, timeZone } = useProjectionClock();
  const currency = view.currency ?? "USD";
  const ladder = view.ladder ?? [];
  const isCurrent = rank.key === view.rank;
  const inProgress = rank.state === "in_progress";
  // Short of its own bar: the row tracks the way back, like the rank being worked on.
  const regaining =
    slipping && (belowOwnBar(rank) || rank.lockedReason != null);
  const tracked = inProgress || regaining;
  const highlight =
    inProgress || (isCurrent && rank.key === "legend" && !slipping);
  const rowSurface = regaining
    ? "rank-row-warn rank-row-warn-stripe"
    : highlight
      ? "bg-accent-tint rank-row-active"
      : "";
  const date = showsDate(rank, regaining)
    ? text.ladder.date(rank, today, timeZone)
    : null;
  const share = rank.key !== "iron" ? rankShareFor(peers, rank.key) : undefined;
  // What the rank frees you to do, on every row: nobody should have to earn one to find out.
  const frees = rankText.freedom(rank);
  const hasBothStats = Boolean(share) && Boolean(date);
  const hasOneStat = Boolean(share) !== Boolean(date);
  return (
    <li
      className={`rank-own flex gap-3.5 border-b border-line px-4 py-4 last:border-b-0 @min-[28rem]:gap-4 @min-[28rem]:px-5 @min-[28rem]:py-5 ${rowSurface}`}
      style={rankStyle(rank)}
    >
      <div className="flex w-12 shrink-0 flex-col items-center">
        {topEdge && (
          <SpineSegment edge={topEdge} position="top" heldRank={view.rank} />
        )}
        <RankCrest
          rank={rank.key ?? null}
          // As tall as the name and the ask beside it, so it reads as part of the heading.
          size="lg"
          look={rankLook(rank, ladder)}
        />
        {bottomEdge && (
          <SpineSegment
            edge={bottomEdge}
            position="bottom"
            heldRank={view.rank}
          />
        )}
      </div>
      <div className="flex min-w-0 flex-1 flex-col gap-3.5">
        <div>
          <div className="flex flex-wrap items-center justify-between gap-x-3 gap-y-1.5">
            <div className="flex flex-wrap items-center gap-2">
              <h3 className="text-[17px] leading-snug font-semibold tracking-tight">
                {rank.name}
              </h3>
              {isCurrent && (
                <span className="inline-flex items-center rounded-full bg-accent-fill px-2.5 py-0.5 text-xs font-semibold text-on-accent">
                  {text.ladder.youAreHere}
                </span>
              )}
            </div>
            <Status rank={rank} ladder={ladder} atRisk={slipping} />
          </div>
          <p className="mt-1 text-sm leading-relaxed text-ink/70">
            <Figures text={text.ladder.describe(rank, currency, tracked)} />
          </p>
        </div>
        {tracked && (
          <ProgressSection
            rank={rank}
            currency={currency}
            regaining={regaining}
          />
        )}
        {(share || date || frees) && (
          <dl
            className={`grid gap-x-6 gap-y-2.5 border-t border-line/70 pt-3 ${
              hasBothStats
                ? "@min-[30rem]:grid-cols-2"
                : hasOneStat
                  ? "@min-[30rem]:grid-cols-[minmax(11rem,2fr)_3fr]"
                  : ""
            }`}
          >
            {share && (
              <Fact label={text.ladder.shareLabel}>
                <Figures
                  text={text.ladder.share(
                    sharePercent(share.share),
                    groupLabel(share.group),
                  )}
                />
              </Fact>
            )}
            {date && (
              <Fact label={text.ladder.dateLabel}>
                <Figures text={date} />
              </Fact>
            )}
            {frees && (
              <Fact label={text.ladder.freesLabel} wide={hasBothStats}>
                {frees}
              </Fact>
            )}
          </dl>
        )}
        <Hint rank={rank} />
      </div>
    </li>
  );
}

/** Whether a row shows when its rank would be reached: not once reached, unless it slipped. */
const showsDate = (rank: RankView, regaining: boolean) =>
  (rank.state !== "reached" || regaining) && !rank.unlocksWith;

/**
 * The nine ranks, Legend at the top, each with its state in words and, for U.S. households, the
 * share of similar households that have reached it (none for Iron: everyone starts there).
 */
export function Ladder({
  view,
  peers,
}: {
  view: RanksView;
  peers?: PeersView;
}) {
  const rows = [...(view.ladder ?? [])].reverse();
  const atRisk = ranksAtRisk(view);
  const sharePeers = peers?.usOnly ? undefined : peers;
  const sharesFrom = rankShareSurvey(peers);
  // Said once under the ladder rather than on every row it applies to.
  const growth = rows
    .filter(
      (rank) =>
        rank.projection === "projected" &&
        showsDate(rank, atRisk.has(rank.key ?? "") && belowOwnBar(rank)),
    )
    .some((rank) => rankText.growthNote(rank, view.growth))
    ? text.ladder.growth(view.growth ?? "")
    : null;
  const notes = [
    sharePeers?.rankShares?.group && sharesFrom
      ? text.ladder.sharesFrom(sharesFrom)
      : null,
    growth,
  ].filter((note): note is string => note != null);
  return (
    <section
      aria-labelledby="rank-ladder"
      className={`${card} @container flex flex-col overflow-hidden`}
    >
      <h2 id="rank-ladder" className="sr-only">
        {text.ladder.heading}
      </h2>
      <AtRiskBanner view={view} />
      <PausedNote view={view} />
      <ol>
        {rows.map((rank, index) => (
          <RankRow
            key={rank.key}
            rank={rank}
            view={view}
            // Held for now, but lost with the rank that slipped, so it isn't "Reached".
            slipping={atRisk.has(rank.key ?? "")}
            peers={sharePeers}
            topEdge={
              index > 0 ? edgeBetween(rows[index - 1], rank, atRisk) : null
            }
            bottomEdge={
              index < rows.length - 1
                ? edgeBetween(rank, rows[index + 1], atRisk)
                : null
            }
          />
        ))}
      </ol>
      {notes.length > 0 && (
        <div className="mt-auto flex flex-col gap-1 border-t border-line bg-ink/[0.02] px-4 py-3.5 text-xs leading-relaxed text-ink/70 @min-[28rem]:px-5">
          {notes.map((note) => (
            <p key={note}>{note}</p>
          ))}
        </div>
      )}
    </section>
  );
}
