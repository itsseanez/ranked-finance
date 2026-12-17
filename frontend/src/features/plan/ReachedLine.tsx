import { ChevronDown } from "lucide-react";
import { useId, useState } from "react";
import { text, type StepContext } from "@/features/plan/text";
import type { PlanStep } from "@/lib/plan";
import { StatusWord, StepNumber } from "@/features/plan/StepCard";

/** "Reached: Iron, Bronze, Silver", which opens to list those ranks' finished steps. */
export function ReachedLine({
  names,
  steps,
  context,
}: {
  names: string[];
  steps: PlanStep[];
  context: StepContext;
}) {
  const [open, setOpen] = useState(false);
  const listId = useId();
  if (names.length === 0) return null;
  // Every reached rank sends at least one finished step; this only guards an empty list.
  if (steps.length === 0)
    return (
      <p className="rounded-xl border border-line bg-card px-4 py-3 text-[15px] font-medium">
        {text.reached.line(names)}
      </p>
    );
  return (
    <div>
      <button
        type="button"
        aria-expanded={open}
        aria-controls={listId}
        onClick={() => setOpen((o) => !o)}
        className="flex w-full items-center justify-between gap-3 rounded-xl border border-line bg-card px-4 py-3 text-left text-[15px] font-medium hover:bg-ink/5 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent"
      >
        <span>{text.reached.line(names)}</span>
        <span className="flex items-center gap-1 text-sm text-ink/70">
          {open ? text.reached.hide : text.reached.show}
          <ChevronDown
            aria-hidden
            className={`size-4 transition-transform motion-reduce:transition-none ${open ? "rotate-180" : ""}`}
          />
        </span>
      </button>
      <ul id={listId} hidden={!open} className="mt-2 flex flex-col gap-2">
        {steps.map((step) => (
          <li
            key={step.id}
            className="flex items-center gap-3 rounded-xl border border-line bg-card px-4 py-3"
          >
            <StepNumber step={step} />
            <span className="min-w-0 flex-1 text-[15px]">
              {text.step.title(step, context)}
            </span>
            <span className="text-sm text-ink/70">
              {text.step.unlocks(step, context.ladder)}
            </span>
            <StatusWord step={step} />
          </li>
        ))}
      </ul>
    </div>
  );
}
