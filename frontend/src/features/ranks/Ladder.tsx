import { LockKeyhole } from "lucide-react";
import { accentButton, card } from "@/components/styles";
import { Link } from "react-router";
import { FixLinks } from "@/components/FixLinks";
import { RankMedal } from "@/components/RankMedal";
import { text } from "@/features/ranks/text";
import { messageFor } from "@/lib/errors";
import {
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

/** The button that tells Legend the user owns no home. Shows why it failed, if it does. */
function NoHomeButton() {
  const answer = useAnswerNoHome();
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
          <Link
            to={`/accounts?account=${rank.hintAccountId}`}
            className={accentButton}
          >
            {hint.linkLabel}
          </Link>
        )}
        {hint.offersNoHome && <NoHomeButton />}
      </div>
    </div>
  );
}

/** What stands on the right of a row: a state word, or a percent and a bar. */
function State({ rank }: { rank: RankView }) {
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
    <div className="w-36">
      <p className="text-right text-sm font-semibold text-accent">
        {text.ladder.percent(percent)}
      </p>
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
function Projection({ rank, ladder }: { rank: RankView; ladder: RankView[] }) {
  const { today, timeZone } = useProjectionClock();
  const line = text.ladder.projection(rank, today, timeZone, ladder);
  return line ? <p className="text-sm text-ink/70">{line}</p> : null;
}

/** The nine ranks, Legend at the top, each with its state in words. */
export function Ladder({ view }: { view: RanksView }) {
  const currency = view.currency ?? "USD";
  const ladder = view.ladder ?? [];
  const rows = [...ladder].reverse();
  return (
    <section
      aria-labelledby="rank-ladder"
      className={`${card} overflow-hidden`}
    >
      <h2 id="rank-ladder" className="sr-only">
        {text.ladder.heading}
      </h2>
      <AtRiskBanner view={view} />
      <ol>
        {rows.map((rank) => {
          const parts = text.parts(rank, currency);
          const inProgress = rank.state === "in_progress";
          return (
            <li
              key={rank.key}
              className={`flex items-center gap-4 border-b border-line p-4 last:border-b-0 ${inProgress ? "bg-accent-tint" : ""}`}
            >
              <RankMedal
                rank={rank.key ?? null}
                size="lg"
                faint={rank.state === "locked"}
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
                  {text.ladder.describe(rank, currency)}
                </p>
                {rank.state !== "reached" && (
                  <Projection rank={rank} ladder={ladder} />
                )}
                {inProgress && parts && (
                  <div className="mt-2 space-y-2 text-sm">
                    <p>{parts.debt}</p>
                    <div>
                      <p>{parts.invested}</p>
                      <progress
                        className="rank-bar mt-1 h-2 w-full max-w-64"
                        max={100}
                        value={parts.investedPercent}
                        aria-label={text.ladder.investedLabel}
                      />
                    </div>
                  </div>
                )}
                {inProgress && !parts && text.requirement(rank, currency) && (
                  <p className="mt-1 text-sm">
                    {text.requirement(rank, currency)}
                  </p>
                )}
                <Hint rank={rank} />
              </div>
              <State rank={rank} />
            </li>
          );
        })}
      </ol>
    </section>
  );
}
