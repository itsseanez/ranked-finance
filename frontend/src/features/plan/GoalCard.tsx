import { badge } from "@/components/styles";
import {
  CardFrame,
  StatusWord,
  StepDate,
  StepProgress,
} from "@/features/plan/StepCard";
import { text, type StepContext } from "@/features/plan/text";
import type { PlanStep } from "@/lib/plan";
import { formatMonth } from "@/lib/money";

/** A personal goal: dashed, so it reads as yours rather than a rank's. */
export function GoalCard({
  step,
  context,
}: {
  step: PlanStep;
  context: StepContext;
}) {
  const title = text.step.title(step, context);
  const detail = text.step.detail(step, context);
  const by = step.targetDate
    ? text.goals.by(formatMonth(step.targetDate.slice(0, 7)))
    : null;
  return (
    <CardFrame step={step} dashed>
      <h3 className="text-[17px] font-semibold">{title}</h3>
      <div className="mt-1.5 flex flex-wrap items-center justify-between gap-2">
        <span
          className={`${badge} border-accent-tint bg-accent-tint text-accent`}
        >
          {text.goals.badge}
        </span>
        <StatusWord step={step} />
      </div>
      <StepProgress step={step} title={title} />
      <div className="mt-2 flex flex-wrap items-baseline justify-between gap-x-4 gap-y-1">
        <p className="text-sm text-ink/70">{detail}</p>
        <StepDate step={step} />
      </div>
      {(by || !step.reachable) && (
        <p className="mt-1 text-sm">
          {by}
          {by && !step.reachable && " · "}
          {!step.reachable && (
            <span className="font-medium text-warn">
              {text.goals.notReachable}
            </span>
          )}
        </p>
      )}
    </CardFrame>
  );
}
