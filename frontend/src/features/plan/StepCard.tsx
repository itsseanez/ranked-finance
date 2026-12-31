import {
  Activity,
  ArrowUp,
  Calendar,
  CalendarClock,
  Check,
  CircleDashed,
  Clock,
  TrendingUp,
  TriangleAlert,
  type LucideIcon,
} from "lucide-react";
import { useContext } from "react";
import { Link } from "react-router";
import { Figures } from "@/components/Figures";
import { SegmentedControl } from "@/components/SegmentedControl";
import { accentButton, badge, textLink } from "@/components/styles";
import { AfterEventStrip } from "@/features/plan/AfterEventTarget";
import { isCostChangeOnly } from "@/features/plan/life-events";
import { rankStyle } from "@/features/plan/rank-style";
import { text, type StepContext } from "@/features/plan/text";
import { AddAccountContext } from "@/lib/add-account";
import { useCanEdit } from "@/lib/can-edit";
import { planStepId } from "@/lib/card-links";
import { messageFor } from "@/lib/errors";
import { type LoanRoute, type PlanStep, useSetLoanRoute } from "@/lib/plan";
import { rankText } from "@/lib/rank-text";
import {
  rankColors,
  rankLook,
  useAnswerNoHome,
  useProjectionClock,
} from "@/lib/ranks";

/**
 * The step's place in the route; a check for a done step, and a calendar for a cost change with
 * nothing to save for, which is a date rather than a step. A step off the route (a reached rank's
 * step that isn't done) has no number, so its circle stays empty.
 */
export function StepNumber({ step }: { step: PlanStep }) {
  const n = step.number ?? 0;
  if (step.status === "done") {
    return (
      <span className="flex size-8 shrink-0 items-center justify-center rounded-full border-2 border-gain/40 bg-gain/[0.08] text-gain-strong">
        <Check className="size-4" aria-hidden />
      </span>
    );
  }
  const look =
    step.status === "now" && (step.recovery || step.kind === "cash_flow")
      ? // The card color, not white: dark mode's warning orange is too light for white text.
        "border-warn bg-warn text-card"
      : step.status === "now"
        ? "border-accent-fill bg-accent-fill text-on-accent"
        : step.status === "next"
          ? "border-accent bg-card text-accent"
          : "border-line bg-card text-ink/70";
  return (
    <span
      className={`flex size-8 shrink-0 items-center justify-center rounded-full border-2 text-sm font-semibold tabular-nums ${look}`}
    >
      {isCostChangeOnly(step) ? (
        <CalendarClock className="size-4" aria-hidden />
      ) : n > 0 ? (
        n
      ) : null}
    </span>
  );
}

type PillTone = "gain" | "accent" | "next" | "quiet";

const pillTones: Record<PillTone, string> = {
  gain: "border-gain/30 bg-gain/[0.08] text-gain-strong",
  accent: "border-accent/25 bg-card font-semibold text-accent",
  next: "border-line bg-ink/[0.03] text-ink/75",
  quiet: "border-line bg-ink/[0.03] text-ink/70",
};

const statusConfig: Record<string, { icon: LucideIcon; tone: PillTone }> = {
  now: { icon: TrendingUp, tone: "accent" },
  next: { icon: ArrowUp, tone: "next" },
  done: { icon: Check, tone: "gain" },
  not_started: { icon: CircleDashed, tone: "quiet" },
  later: { icon: Clock, tone: "quiet" },
  waiting: { icon: Clock, tone: "quiet" },
  upcoming: { icon: Clock, tone: "quiet" },
  active: { icon: Activity, tone: "next" },
};

/** The status pill ("Now", "Next", "Later", "Waiting", "Done"...), icon and word together. */
export function StatusPill({ step }: { step: PlanStep }) {
  const word = text.step.statusWord(step);
  if (!word) return null;
  const config = statusConfig[text.step.statusKey(step)] ?? statusConfig.later;
  const Icon = config.icon;
  return (
    <span
      className={`${badge} shrink-0 whitespace-nowrap ${pillTones[config.tone]}`}
    >
      <Icon className="size-3.5" aria-hidden />
      {word}
    </span>
  );
}

/** When the step is done at the current pace, never color alone. */
export function StepDate({ step }: { step: PlanStep }) {
  const { today, timeZone } = useProjectionClock();
  if (step.status === "done") return null;
  const line = text.step.date(step, today, timeZone);
  if (!line) return null;
  if (step.projection === "no_pace") {
    return (
      <span className="inline-flex shrink-0 items-center gap-1.5 text-sm font-medium text-warn">
        <TriangleAlert className="size-3.5 shrink-0" aria-hidden />
        {line}
      </span>
    );
  }
  if (step.projection === "waiting") {
    return (
      <span className="inline-flex min-w-0 items-center gap-1.5 text-sm text-ink/70">
        <Clock className="size-3.5 shrink-0 text-ink/50" aria-hidden />
        {line}
      </span>
    );
  }
  return (
    <span className="inline-flex shrink-0 items-center gap-1.5 text-sm text-ink/85 tabular-nums">
      <Calendar className="size-3.5 shrink-0 text-ink/50" aria-hidden />
      <Figures text={line} />
    </span>
  );
}

/** A step's progress bar and percent readout, shown for every non-done step with a percent. */
export function StepProgress({
  step,
  title,
  ownBar = false,
}: {
  step: PlanStep;
  title: string;
  ownBar?: boolean;
}) {
  if (step.percent == null || step.status === "done") return null;
  return (
    <div className="flex items-center gap-3">
      <progress
        className={`rank-bar h-2 min-w-0 flex-1 ${ownBar ? "rank-bar-own" : ""}`}
        max={100}
        value={step.percent}
        aria-label={text.step.progress(title)}
      />
      <span className="min-w-10 shrink-0 text-right text-sm font-semibold text-ink/85 tabular-nums">
        {text.step.percent(step.percent)}
      </span>
    </div>
  );
}

/** "Build the cover" or "Pay it off" for a low-rate loan. Shows the choice while it saves. */
function RouteChoice({ step, title }: { step: PlanStep; title: string }) {
  const setRoute = useSetLoanRoute();
  const canEdit = useCanEdit();
  const value = (
    setRoute.isPending ? setRoute.variables.route : step.route
  ) as LoanRoute;
  // A guest sees the route the plan takes (in the step's words) but can't change it.
  if (!canEdit) return null;
  return (
    <div className="mt-3 rounded-xl border border-line/80 bg-ink/[0.02] p-3">
      <p className="mb-2 text-xs font-medium text-ink/70">
        {text.step.route.label}
      </p>
      <SegmentedControl
        legend={text.step.route.legend(title)}
        value={value}
        onChange={(route) =>
          step.accountId &&
          setRoute.mutate({ accountId: step.accountId, route })
        }
        options={[
          { value: "pay_off", label: text.step.route.payOff },
          { value: "build_cover", label: text.step.route.buildCover },
        ]}
      />
      <p className="mt-2 text-xs text-ink/70">{text.step.route.helper}</p>
      {setRoute.isError && (
        <p role="alert" className="mt-1.5 text-sm text-debt">
          {messageFor(setRoute.error)}
        </p>
      )}
    </div>
  );
}

/** The button that tells Legend the user owns no home. */
function NoHomeButton() {
  const answer = useAnswerNoHome();
  if (!useCanEdit()) return null;
  return (
    <>
      <button
        type="button"
        className={accentButton}
        disabled={answer.isPending}
        onClick={() => answer.mutate()}
      >
        {rankText.noHomeLabel}
      </button>
      {answer.isError && (
        <p role="alert" className="basis-full text-sm text-debt">
          {messageFor(answer.error)}
        </p>
      )}
    </>
  );
}

/** A Diamond-to-Legend step's question (which home is yours, link a loan), matching Ladder.tsx. */
function Hint({ step }: { step: PlanStep }) {
  const hint = rankText.rankHint({ hint: step.hint });
  if (!hint) return null;
  return (
    <div className="rank-row-warn mt-3 rounded-xl border border-warn/30 p-3.5 text-sm">
      <div className="flex items-start gap-2.5">
        <TriangleAlert
          className="mt-0.5 size-4 shrink-0 text-warn"
          aria-hidden
        />
        <div className="min-w-0 flex-1">
          <p className="font-medium text-warn">{hint.text}</p>
          <div className="mt-2.5 flex flex-wrap items-center gap-2">
            {step.hintAccountId && (
              <Link
                to={`/accounts/${step.hintAccountId}`}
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

const accountLinkActions = new Set([
  "pay_off_debt",
  "save_emergency_fund",
  "build_cover",
  "covered",
]);

/** Direct in-card action or link to the account behind the step. */
function StepAction({ step }: { step: PlanStep }) {
  const canEdit = useCanEdit();
  // Read the context directly so unit tests rendering StepCard alone still work.
  const openAddAccount = useContext(AddAccountContext);

  if (step.action === "add_account" && canEdit) {
    return (
      <div className="mt-3">
        {openAddAccount ? (
          <button
            type="button"
            className={accentButton}
            onClick={() => openAddAccount(undefined, { chooseType: "all" })}
          >
            {text.step.actions.addAccount}
          </button>
        ) : (
          <Link to="/settings/accounts" className={accentButton}>
            {text.step.actions.addAccount}
          </Link>
        )}
      </div>
    );
  }
  if (step.action === "choose_emergency_fund" && canEdit) {
    return (
      <div className="mt-3">
        <Link to="/settings/accounts" className={accentButton}>
          {text.step.actions.chooseEmergencyFund}
        </Link>
      </div>
    );
  }
  if (step.action === "enter_apr" && step.accountId && canEdit) {
    return (
      <div className="mt-3">
        <Link to={`/accounts/${step.accountId}`} className={accentButton}>
          {text.step.actions.enterApr}
        </Link>
      </div>
    );
  }
  if (
    accountLinkActions.has(step.action ?? "") &&
    step.accountId &&
    step.accountName
  ) {
    const showInstitution =
      step.institutionName && step.institutionName !== step.accountName;
    return (
      <p className="mt-2 flex flex-wrap items-center gap-x-1.5 gap-y-0.5 text-sm">
        <Link to={`/accounts/${step.accountId}`} className={textLink}>
          {text.step.actions.viewAccount(step.accountName)}
        </Link>
        {showInstitution && (
          <span className="text-xs text-ink/60">· {step.institutionName}</span>
        )}
      </p>
    );
  }
  return null;
}

/**
 * One rank step row inside its rank's grouped card: number, title, status pill, progress bar,
 * numbers and projected date, direct action or account link, and any warning hint or loan choice.
 * Body details stay full-width on narrow phones and indent beneath the title on wider layouts.
 */
export function StepCard({
  step,
  context,
}: {
  step: PlanStep;
  context: StepContext;
}) {
  const { today, timeZone } = useProjectionClock();
  const title = text.step.title(step, context);
  const detail = text.step.detail(step, context);
  const tag = text.step.recoveryTag(step, context.ladder);
  const part = text.step.part(step);
  const dateLine =
    step.status !== "done" ? text.step.date(step, today, timeZone) : null;
  const rank = context.ladder.find((r) => r.key === step.rank);
  const hidden = rankLook(rank, context.ladder) === "hidden";
  const rowSurface = step.recovery
    ? "rank-row-warn rank-row-warn-stripe"
    : step.status === "now"
      ? "bg-accent-tint rank-row-active"
      : step.status === "done"
        ? "bg-ink/[0.015]"
        : "bg-card";
  const hasProgress = step.percent != null && step.status !== "done";
  const hasMeta = Boolean(detail) || Boolean(dateLine);
  const action = <StepAction step={step} />;
  return (
    <li
      // A done step is number 0, which many share, so only a real place makes an id.
      id={step.number ? planStepId(step.number) : undefined}
      tabIndex={step.number != null ? -1 : undefined}
      aria-current={step.status === "now" ? "step" : undefined}
      style={rankStyle(step.rank)}
      className={`rank-own scroll-mt-4 px-4 py-4 focus:outline-none @min-[28rem]:px-5 @min-[28rem]:py-5 ${rowSurface}`}
    >
      {tag && (
        <p className="mb-2.5 flex items-center gap-1.5 text-sm font-semibold text-warn @min-[28rem]:pl-11">
          <TriangleAlert className="size-4 shrink-0" aria-hidden />
          {tag}
        </p>
      )}
      <div className="flex items-start gap-3">
        <StepNumber step={step} />
        <div className="min-w-0 flex-1">
          <div className="flex flex-wrap items-start justify-between gap-x-3 gap-y-1.5 pt-0.5">
            <h4 className="min-w-0 flex-1 text-[16px] leading-snug font-semibold tracking-tight">
              {title}
            </h4>
            <StatusPill step={step} />
          </div>
          {(step.recovery || part) && (
            <div className="mt-1.5">
              <span className={`${badge} border-line bg-card text-ink/80`}>
                {step.recovery ? (
                  <>
                    <span
                      aria-hidden
                      className="size-2 rounded-full"
                      style={{
                        background: hidden
                          ? "var(--color-locked)"
                          : rankColors[step.rank ?? ""],
                      }}
                    />
                    {text.step.unlocks(step, context.ladder)}
                  </>
                ) : (
                  part
                )}
              </span>
            </div>
          )}
        </div>
      </div>
      <div className="@min-[28rem]:pl-11">
        {hasProgress && (
          <div className="mt-3">
            <StepProgress step={step} title={title} ownBar />
          </div>
        )}
        {hasMeta && (
          <div className="mt-2.5 flex flex-wrap items-baseline justify-between gap-x-4 gap-y-1">
            {detail ? (
              <p className="text-sm text-ink/70 tabular-nums">
                <Figures text={detail} />
              </p>
            ) : (
              <span />
            )}
            <StepDate step={step} />
          </div>
        )}
        {step.afterEvent && (
          <AfterEventStrip
            step={step}
            after={step.afterEvent}
            context={context}
            advice
          />
        )}
        {action}
        <Hint step={step} />
        {step.route && <RouteChoice step={step} title={title} />}
      </div>
    </li>
  );
}
