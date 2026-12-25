import { Check, LockKeyhole, TriangleAlert } from "lucide-react";
import type { CSSProperties, ReactNode, Ref } from "react";
import { Link } from "react-router";
import { planStepId } from "@/lib/card-links";
import { SegmentedControl } from "@/components/SegmentedControl";
import { accentButton, badge, card } from "@/components/styles";
import { text, type StepContext } from "@/features/plan/text";
import { messageFor } from "@/lib/errors";
import { useCanEdit } from "@/lib/can-edit";
import { type LoanRoute, type PlanStep, useSetLoanRoute } from "@/lib/plan";
import { rankText } from "@/lib/rank-text";
import {
  rankColors,
  rankLook,
  useAnswerNoHome,
  useProjectionClock,
} from "@/lib/ranks";

/**
 * The step's place in the route; a check for a done step. A step off the route (a reached rank's
 * step that isn't done) has no number, so its circle stays empty.
 */
export function StepNumber({ step }: { step: PlanStep }) {
  const n = step.number ?? 0;
  if (step.status === "done") {
    return (
      <span className="flex size-8 shrink-0 items-center justify-center rounded-full border-2 border-gain text-gain">
        <Check className="size-4" aria-hidden />
      </span>
    );
  }
  return (
    <span
      className={`flex size-8 shrink-0 items-center justify-center rounded-full border-2 text-sm font-semibold ${
        step.status === "now"
          ? "border-accent-fill bg-accent-fill text-on-accent"
          : step.status === "next"
            ? "border-accent text-accent"
            : "border-line text-ink/70"
      }`}
    >
      {n > 0 ? n : null}
    </span>
  );
}

/** The status word on the right ("Now · 82%", "Next", "Done"), colored but never color alone. */
export function StatusWord({ step }: { step: PlanStep }) {
  const tone =
    step.status === "now"
      ? "font-semibold text-accent"
      : step.status === "done"
        ? "font-medium text-gain"
        : "text-ink/70";
  return <span className={`text-sm ${tone}`}>{text.step.status(step)}</span>;
}

/** When the step is done at the current pace, on the right of the detail line. */
export function StepDate({ step }: { step: PlanStep }) {
  const { today, timeZone } = useProjectionClock();
  if (step.status === "done") return null;
  const line = text.step.date(step, today, timeZone);
  return line ? (
    <span className="shrink-0 text-sm font-medium">{line}</span>
  ) : null;
}

/** A card's progress bar, shown only when the step has a percent (never for debts). */
export function StepProgress({
  step,
  title,
}: {
  step: PlanStep;
  title: string;
}) {
  if (step.percent == null || step.status === "done") return null;
  return (
    <progress
      className="rank-bar mt-3 h-1.5 w-full"
      max={100}
      value={step.percent}
      aria-label={text.step.progress(title)}
    />
  );
}

/** The frame both kinds of card share: number on the left, then the step's rows. */
export function CardFrame({
  step,
  dashed = false,
  frameRef,
  style,
  children,
}: {
  step: PlanStep;
  dashed?: boolean;
  /** For a card that can be dragged: the element that moves, and how it's moved. */
  frameRef?: Ref<HTMLLIElement>;
  style?: CSSProperties;
  children: ReactNode;
}) {
  const border =
    step.status === "now"
      ? "border-accent"
      : dashed
        ? "border-dashed border-ink/40"
        : "border-line";
  return (
    <li
      ref={frameRef}
      // A link target ("Step 1 of your plan" on Home goes to /plan#step-1).
      id={step.number != null ? planStepId(step.number) : undefined}
      tabIndex={step.number != null ? -1 : undefined}
      style={style}
      className={`${card} flex scroll-mt-4 gap-4 p-4 focus:outline-none sm:p-5 ${border}`}
      aria-current={step.status === "now" ? "step" : undefined}
    >
      <StepNumber step={step} />
      <div className="min-w-0 flex-1">{children}</div>
    </li>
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
    <div className="mt-3">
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
      {setRoute.isError && (
        <p role="alert" className="mt-1 text-sm text-debt">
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

/** A Diamond-to-Legend step's question (which home is yours, link a loan), as on the Ranks page. */
function Hint({ step }: { step: PlanStep }) {
  const hint = rankText.rankHint({ hint: step.hint });
  if (!hint) return null;
  return (
    <div className="mt-2 text-sm">
      <p className="text-warn">{hint.text}</p>
      <div className="mt-2 flex flex-wrap items-center gap-2">
        {step.hintAccountId && (
          <Link to={`/accounts/${step.hintAccountId}`} className={accentButton}>
            {hint.linkLabel}
          </Link>
        )}
        {hint.offersNoHome && <NoHomeButton />}
      </div>
    </div>
  );
}

/**
 * One rank step: what to do, the rank it unlocks, where it stands, and when it's done. Locked in
 * place (the lock and "Rank step" say so).
 */
export function StepCard({
  step,
  context,
}: {
  step: PlanStep;
  context: StepContext;
}) {
  const title = text.step.title(step, context);
  const detail = text.step.detail(step, context);
  const tag = text.step.recoveryTag(step, context.ladder);
  const rank = context.ladder.find((r) => r.key === step.rank);
  // An out-of-reach rank keeps its color to itself here too.
  const hidden = rankLook(rank, context.ladder) === "hidden";
  return (
    <CardFrame step={step}>
      {tag && (
        <p className="mb-2 flex items-center gap-1.5 text-sm font-semibold text-warn">
          <TriangleAlert className="size-4" aria-hidden />
          {tag}
        </p>
      )}
      <div className="flex items-start justify-between gap-3">
        <h3 className="text-[17px] font-semibold">{title}</h3>
        <span className="flex shrink-0 items-center gap-1 text-xs text-ink/70">
          <LockKeyhole className="size-3.5" aria-hidden />
          {text.step.rankStep}
        </span>
      </div>
      <div className="mt-1.5 flex flex-wrap items-center justify-between gap-2">
        <span className={`${badge} border-line bg-ink/5`}>
          <span
            aria-hidden
            className="size-2.5 rounded-full"
            style={{
              background: hidden
                ? "var(--color-locked)"
                : rankColors[step.rank ?? ""],
            }}
          />
          {text.step.unlocks(step, context.ladder)}
        </span>
        <StatusWord step={step} />
      </div>
      <StepProgress step={step} title={title} />
      {(detail || step.status !== "done") && (
        <div className="mt-2 flex flex-wrap items-baseline justify-between gap-x-4 gap-y-1">
          <p className="text-sm text-ink/70">{detail}</p>
          <StepDate step={step} />
        </div>
      )}
      <Hint step={step} />
      {step.route && <RouteChoice step={step} title={title} />}
    </CardFrame>
  );
}
