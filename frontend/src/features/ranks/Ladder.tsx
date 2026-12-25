import { LockKeyhole, LockKeyholeOpen } from "lucide-react";
import { Figures } from "@/components/Figures";
import { accentButton, card } from "@/components/styles";
import { Link } from "react-router";
import { FixLinks } from "@/components/FixLinks";
import { RankMedal } from "@/components/RankMedal";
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
    <output className="block border-b border-warn bg-card p-4">
      <p className="text-sm font-semibold text-warn">
        {text.atRisk.headline(rank.name ?? "")}
      </p>
      <p className="mt-1 text-[15px]">
        <span className="font-semibold">{fix.text}</span>
        {!fix.hasDays && (
          <>
            {" · "}
            {text.atRisk.daysToRecover(risk.daysLeft ?? 0)}
          </>
        )}
      </p>
      <FixLinks links={fix.links} />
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
    <p className="border-b border-line bg-card p-4 text-sm text-ink/70">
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
    <div className="mt-1 text-sm">
      <p className="text-warn">{hint.text}</p>
      <div className="mt-2 flex flex-wrap items-center gap-2">
        {rank.hintAccountId && (
          <Link to={`/accounts/${rank.hintAccountId}`} className={accentButton}>
            {hint.linkLabel}
          </Link>
        )}
        {hint.offersNoHome && <NoHomeButton />}
      </div>
    </div>
  );
}

/** What stands on the right of a row: a state word, or a percent and a bar. */
function State({
  rank,
  ladder,
  atRisk,
}: {
  rank: RankView;
  ladder: RankView[];
  atRisk: boolean;
}) {
  // Met on its own but waiting on a lower rank: an open lock and what unlocks it, not "Locked". A
  // held rank at risk reads the same when only a lower rank slipped.
  const unlocks = text.ladder.unlocks(rank, ladder);
  if (unlocks) {
    return (
      <span className="inline-flex items-center gap-1.5 text-sm font-medium whitespace-nowrap text-ink/80">
        <LockKeyholeOpen className="size-4 text-ink/60" aria-hidden />
        {unlocks}
      </span>
    );
  }
  if (atRisk) {
    // Short of its own bar, it shows how far back it is.
    const back = belowOwnBar(rank) ? percentOf(rank) : null;
    if (back != null)
      return (
        <ProgressState
          rank={rank}
          percent={back}
          label={text.ladder.atRiskPercent(back)}
          className="text-warn"
        />
      );
    return (
      <span className="text-sm font-medium whitespace-nowrap text-warn">
        {text.ladder.atRisk}
      </span>
    );
  }
  const state = rank.state ?? "";
  if (state === "locked") {
    // A lock icon, with the word kept for screen readers.
    return (
      <span className="text-ink/50">
        <LockKeyhole className="size-4" aria-hidden />
        <span className="sr-only">{text.ladder.states.locked}</span>
      </span>
    );
  }
  if (state !== "in_progress") {
    return (
      <span
        className={`text-sm ${state === "reached" ? "font-medium text-gain" : "text-ink/70"}`}
      >
        {text.ladder.states[state]}
      </span>
    );
  }
  const percent = percentOf(rank);
  if (percent == null)
    return (
      <span className="text-sm font-semibold text-accent">
        {text.ladder.inProgress}
      </span>
    );
  return (
    <ProgressState
      rank={rank}
      percent={percent}
      label={text.ladder.percent(percent)}
      className="text-accent"
    />
  );
}

/** A percent in words over its bar. */
function ProgressState({
  rank,
  percent,
  label,
  className,
}: {
  rank: RankView;
  percent: number;
  label: string;
  className: string;
}) {
  return (
    <div className="w-36 shrink-0">
      <p className={`text-right text-sm font-semibold ${className}`}>{label}</p>
      <progress
        className="rank-bar mt-1 h-2 w-full"
        max={100}
        value={percent}
        aria-label={text.ladder.progressLabel(rank.name ?? "")}
      />
    </div>
  );
}

/** When this rank would be reached at the current pace; nothing when the server can't say. */
function Projection({
  rank,
  ladder,
  growth,
}: {
  rank: RankView;
  ladder: RankView[];
  growth?: string;
}) {
  const { today, timeZone } = useProjectionClock();
  const line = text.ladder.projection(rank, today, timeZone, ladder, growth);
  return line ? (
    <p className="text-sm text-ink/70">
      <Figures text={line} />
    </p>
  ) : null;
}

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
  const currency = view.currency ?? "USD";
  const ladder = view.ladder ?? [];
  const rows = [...ladder].reverse();
  const atRisk = ranksAtRisk(view);
  const sharePeers = peers?.usOnly ? undefined : peers;
  const sharesFrom = rankShareSurvey(peers);
  return (
    <section
      aria-labelledby="rank-ladder"
      className={`${card} flex flex-col overflow-hidden`}
    >
      <h2 id="rank-ladder" className="sr-only">
        {text.ladder.heading}
      </h2>
      <AtRiskBanner view={view} />
      <PausedNote view={view} />
      <ol>
        {rows.map((rank) => {
          const inProgress = rank.state === "in_progress";
          // Held for now, but lost with the rank that slipped, so it isn't "Reached" and what it
          // frees you to do isn't true now.
          const slipping = atRisk.has(rank.key ?? "");
          // Short of its own bar: the row tracks the way back, like the rank being worked on.
          const regaining =
            slipping && (belowOwnBar(rank) || rank.lockedReason != null);
          const needs = [
            text.requirement(rank, currency),
            regaining ? rankText.toGo(rank, currency) : "",
          ]
            .filter(Boolean)
            .join(" · ");
          const share =
            rank.key !== "iron"
              ? rankShareFor(sharePeers, rank.key)
              : undefined;
          return (
            <li
              key={rank.key}
              className={`flex items-center gap-4 border-b border-line p-4 last:border-b-0 ${inProgress ? "bg-accent-tint" : ""}`}
            >
              <RankMedal
                rank={rank.key ?? null}
                size="lg"
                // A waiting rank's own number is met, so its insignia shows in full.
                faint={rank.state === "locked" && !rank.unlocksWith}
              />
              <div className="min-w-0 flex-1">
                <div className="flex flex-wrap items-center gap-2">
                  <h3 className="text-base font-semibold">{rank.name}</h3>
                  {rank.key === view.rank && (
                    <span className="rounded-full bg-accent-fill px-2 py-0.5 text-xs font-semibold text-white">
                      {text.ladder.youAreHere}
                    </span>
                  )}
                </div>
                <p className="text-sm text-ink/70">
                  <Figures text={text.ladder.describe(rank, currency)} />
                </p>
                {/* What the rank frees you to do, in peace of mind or freedom. */}
                {!slipping && (
                  <p className="text-sm text-ink">{rankText.freedom(rank)}</p>
                )}
                {share && (
                  <p className="text-sm text-ink/70">
                    <Figures
                      text={text.ladder.share(
                        sharePercent(share.share),
                        groupLabel(share.group),
                      )}
                    />
                  </p>
                )}
                {(rank.state !== "reached" || regaining) &&
                  !rank.unlocksWith && (
                    <Projection
                      rank={rank}
                      ladder={ladder}
                      growth={view.growth}
                    />
                  )}
                {(inProgress || regaining) && needs && (
                  <p className="mt-1 text-sm">
                    <Figures text={needs} />
                  </p>
                )}
                <Hint rank={rank} />
              </div>
              <State rank={rank} ladder={ladder} atRisk={slipping} />
            </li>
          );
        })}
      </ol>
      {sharePeers?.rankShares?.group && sharesFrom && (
        <p className="mt-auto border-t border-line px-4 py-3 text-xs text-ink/70">
          {text.ladder.sharesFrom(sharesFrom)}
        </p>
      )}
    </section>
  );
}
