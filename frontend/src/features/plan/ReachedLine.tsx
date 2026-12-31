import { ChevronDown } from "lucide-react";
import { useId, useState } from "react";
import { RankCrest } from "@/components/RankCrest";
import {
  AfterEventCallout,
  AfterEventStrip,
} from "@/features/plan/AfterEventTarget";
import { StatusPill, StepNumber } from "@/features/plan/StepCard";
import { text, type StepContext } from "@/features/plan/text";
import type { PlanStep } from "@/lib/plan";

/** "Reached: Iron, Bronze, Silver", with mini crests and count, expanding to finished steps. */
export function ReachedLine({
  reachedKeys = [],
  names,
  steps,
  context,
}: {
  reachedKeys?: string[];
  names: string[];
  steps: PlanStep[];
  context: StepContext;
}) {
  const [open, setOpen] = useState(false);
  const listId = useId();
  if (names.length === 0) return null;
  const totalRanks = context.ladder.length;
  const countText =
    totalRanks > 0
      ? text.reached.ofTotal(reachedKeys.length || names.length, totalRanks)
      : null;

  const summary = (
    <div className="flex min-w-0 flex-1 flex-wrap items-center gap-x-3 gap-y-2">
      {reachedKeys.length > 0 && (
        <span className="flex shrink-0 items-center gap-0.5" aria-hidden>
          {reachedKeys.map((key) => (
            <RankCrest key={key} rank={key} size="sm" look="filled" />
          ))}
        </span>
      )}
      <div className="min-w-0">
        <p className="text-[15px] leading-snug font-semibold">
          {text.reached.line(names)}
        </p>
        {countText && <p className="text-xs text-ink/70">{countText}</p>}
      </div>
    </div>
  );

  // Every reached rank sends at least one finished step; this only guards an empty list.
  if (steps.length === 0) {
    return (
      <div className="flex items-center rounded-2xl border border-line bg-card px-4 py-3.5 @min-[28rem]:px-5">
        {summary}
      </div>
    );
  }
  // Gold's target can move after it's reached, which the closed list would hide.
  const moving = steps.find((step) => step.afterEvent);
  return (
    <div>
      <button
        type="button"
        aria-expanded={open}
        aria-controls={listId}
        onClick={() => setOpen((o) => !o)}
        className="flex w-full items-center justify-between gap-3 rounded-2xl border border-line bg-card px-4 py-3.5 text-left hover:bg-ink/[0.03] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent @min-[28rem]:px-5"
      >
        {summary}
        <span className="flex shrink-0 items-center gap-1.5 text-sm font-medium text-ink/70">
          {open ? text.reached.hide : text.reached.show}
          <ChevronDown
            aria-hidden
            className={`size-4 transition-transform motion-reduce:transition-none ${open ? "rotate-180" : ""}`}
          />
        </span>
      </button>
      {moving?.afterEvent && (
        <AfterEventCallout
          step={moving}
          after={moving.afterEvent}
          context={context}
        />
      )}
      <ul
        id={listId}
        hidden={!open}
        className="mt-2 divide-y divide-line overflow-hidden rounded-2xl border border-line bg-card"
      >
        {steps.map((step) => (
          <li key={step.id} className="px-4 py-3.5 @min-[28rem]:px-5">
            <div className="flex items-center gap-3">
              <StepNumber step={step} />
              <div className="min-w-0 flex-1">
                <p className="text-[15px] leading-snug font-medium">
                  {text.step.title(step, context)}
                </p>
                <p className="text-xs text-ink/70">
                  {text.step.unlocks(step, context.ladder)}
                </p>
              </div>
              <StatusPill step={step} />
            </div>
            {step.afterEvent && (
              <div className="@min-[28rem]:pl-11">
                <AfterEventStrip
                  step={step}
                  after={step.afterEvent}
                  context={context}
                />
              </div>
            )}
          </li>
        ))}
      </ul>
    </div>
  );
}
