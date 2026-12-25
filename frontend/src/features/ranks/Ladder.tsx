import { useId, type CSSProperties, type ReactNode } from "react";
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
  rankAccent,
  rankBanners,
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
    <div className="text-sm">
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

type Tone = "gain" | "warn" | "accent" | "quiet";
const tones: Record<Tone, string> = {
  gain: "border-gain/40 text-gain",
  warn: "border-warn/50 text-warn",
  accent: "border-accent/50 text-accent",
  quiet: "border-line text-ink/70",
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
      // A lock icon, with the word kept for screen readers.
      return (
        <span className="text-ink/50">
          <LockKeyhole className="size-4" aria-hidden />
          <span className="sr-only">{states.locked}</span>
        </span>
      );
  }
}

/** A rank's colors for its medal and its bar: the banner's two tones and the rank's own accent. */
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

/**
 * The insignia struck on a medal: a ribbon over a round metal disc with a beveled rim and a
 * recessed face, all shaded from the rank's own color. A locked rank's medal is faint.
 */
function MountedMedal({ rank }: { rank: RankView }) {
  const id = useId();
  // A waiting rank's own number is met, so its medal shows in full.
  const faint = rank.state === "locked" && !rank.unlocksWith;
  return (
    <span className="relative h-24 w-[72px] shrink-0">
      <svg
        viewBox="0 0 72 96"
        className={`absolute inset-0 ${faint ? "opacity-45" : ""}`}
        aria-hidden
      >
        <defs>
          <linearGradient id={`${id}rim`} x1="0.15" y1="0" x2="0.85" y2="1">
            <stop offset="0" className="medal-shine" />
            <stop offset="0.3" className="medal-metal" />
            <stop offset="0.55" className="medal-shade" />
            <stop offset="0.8" className="medal-metal" />
            <stop offset="1" className="medal-shine" />
          </linearGradient>
          {/* The rim's light reversed, so the inner edge reads as cut into the metal. */}
          <linearGradient id={`${id}bevel`} x1="0.15" y1="0" x2="0.85" y2="1">
            <stop offset="0" className="medal-shade" />
            <stop offset="1" className="medal-shine" />
          </linearGradient>
          <radialGradient id={`${id}face`} cx="0.38" cy="0.28" r="0.85">
            <stop offset="0" className="medal-face-lit" />
            <stop offset="1" className="medal-face" />
          </radialGradient>
        </defs>
        {/* Two ribbon tails crossing behind the disc, each with a pale center stripe. */}
        <path d="M14 0H32L46 34H28Z" className="medal-ribbon-back" />
        <path
          d="M20.5 0H25.5L39.5 34H34.5Z"
          className="medal-stripe"
          opacity="0.55"
        />
        <path d="M58 0H40L26 34H44Z" className="medal-ribbon" />
        <path d="M51.5 0H46.5L32.5 34H37.5Z" className="medal-stripe" />
        <circle cx="36" cy="61" r="34" className="medal-shadow" />
        <circle cx="36" cy="60" r="34" fill={`url(#${id}rim)`} />
        <circle cx="36" cy="60" r="28.5" fill={`url(#${id}bevel)`} />
        <circle cx="36" cy="60" r="27" fill={`url(#${id}face)`} />
      </svg>
      <span className="absolute inset-x-0 top-6 grid h-[72px] place-items-center">
        <RankMedal rank={rank.key ?? null} size="lg" faint={faint} />
      </span>
    </span>
  );
}

/** Where you stand on the rank's own rule: the bar with its percent, then the amounts under it. */
function ProgressSection({
  rank,
  currency,
}: {
  rank: RankView;
  currency: string;
}) {
  const percent = percentOf(rank);
  const standing = text.ladder.standing(rank, currency);
  const toGo = text.ladder.toGo(rank, currency);
  if (percent == null && !standing) return null;
  return (
    <div className="flex flex-col gap-1.5">
      {percent != null && (
        <div className="flex items-center gap-3">
          <progress
            className="rank-bar rank-bar-own h-2 min-w-0 flex-1"
            max={100}
            value={percent}
            aria-label={text.ladder.progressLabel(rank.name ?? "")}
          />
          <span className="w-10 text-right text-sm font-semibold tabular-nums">
            {text.ladder.percent(percent)}
          </span>
        </div>
      )}
      <p className="flex flex-wrap justify-between gap-x-4 text-sm text-ink/70">
        <span>
          <Figures text={standing} />
        </span>
        {toGo && (
          <span>
            <Figures text={toGo} />
          </span>
        )}
      </p>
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
      <dt className="text-xs text-ink/60">{label}</dt>
      <dd className="mt-0.5 text-sm text-ink/80">{children}</dd>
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
}: {
  rank: RankView;
  view: RanksView;
  slipping: boolean;
  peers: PeersView | undefined;
}) {
  const { today, timeZone } = useProjectionClock();
  const currency = view.currency ?? "USD";
  const ladder = view.ladder ?? [];
  const inProgress = rank.state === "in_progress";
  // Short of its own bar: the row tracks the way back, like the rank being worked on.
  const regaining =
    slipping && (belowOwnBar(rank) || rank.lockedReason != null);
  const tracked = inProgress || regaining;
  const date = showsDate(rank, regaining)
    ? text.ladder.date(rank, today, timeZone)
    : null;
  const share = rank.key !== "iron" ? rankShareFor(peers, rank.key) : undefined;
  // What the rank frees you to do, on every row: nobody should have to earn one to find out.
  const frees = rankText.freedom(rank);
  return (
    <li
      className={`rank-own flex gap-4 border-b border-line p-5 last:border-b-0 ${inProgress ? "bg-accent-tint" : ""}`}
      style={rankStyle(rank)}
    >
      <MountedMedal rank={rank} />
      <div className="flex min-w-0 flex-1 flex-col gap-4">
        <div>
          <div className="flex flex-wrap items-center justify-between gap-x-4 gap-y-1">
            <div className="flex flex-wrap items-center gap-2">
              <h3 className="text-base font-semibold">{rank.name}</h3>
              {rank.key === view.rank && (
                <span className="rounded-full bg-accent-fill px-2 py-0.5 text-xs font-semibold text-white">
                  {text.ladder.youAreHere}
                </span>
              )}
            </div>
            <Status rank={rank} ladder={ladder} atRisk={slipping} />
          </div>
          <p className="mt-0.5 text-sm text-ink/70">
            <Figures text={text.ladder.describe(rank, currency, tracked)} />
          </p>
        </div>
        {tracked && <ProgressSection rank={rank} currency={currency} />}
        {(share || date || frees) && (
          <dl className="grid gap-x-6 gap-y-3 @min-[30rem]:grid-cols-2">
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
              <Fact
                label={text.ladder.freesLabel}
                wide={Boolean(share) === Boolean(date)}
              >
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
        {rows.map((rank) => (
          <RankRow
            key={rank.key}
            rank={rank}
            view={view}
            // Held for now, but lost with the rank that slipped, so it isn't "Reached".
            slipping={atRisk.has(rank.key ?? "")}
            peers={sharePeers}
          />
        ))}
      </ol>
      {notes.length > 0 && (
        <div className="mt-auto flex flex-col gap-1 border-t border-line px-5 py-3 text-xs text-ink/70">
          {notes.map((note) => (
            <p key={note}>{note}</p>
          ))}
        </div>
      )}
    </section>
  );
}
