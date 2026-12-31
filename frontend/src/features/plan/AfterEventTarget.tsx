import { CalendarClock } from "lucide-react";
import { Figures } from "@/components/Figures";
import {
  dualTarget,
  isoDay,
  lifeEventText,
  type DualTarget,
} from "@/features/plan/life-events";
import { iconTile } from "@/features/plan/look";
import type { StepContext } from "@/features/plan/text";
import type { AfterEventTargetView, PlanStep } from "@/lib/plan";
import { rankName } from "@/lib/plan-text";
import { useProjectionClock } from "@/lib/ranks";

type Props = {
  step: PlanStep;
  after: AfterEventTargetView;
  context: StepContext;
};

function useDualTarget({ step, after, context }: Props): DualTarget {
  const { today, timeZone } = useProjectionClock();
  return dualTarget(step, after, {
    currency: context.currency,
    rank: rankName(step.rank, context.ladder),
    today: isoDay(today, timeZone),
  });
}

/** "After Move out (Oct 2027)", never breaking inside the date. */
function Label({ label, when }: { label: string; when?: string | null }) {
  return (
    <>
      {label}
      {when && (
        <>
          {" "}
          <span className="whitespace-nowrap">{when}</span>
        </>
      )}
    </>
  );
}

/** One of the two targets: beside its label on a phone, under it from 28rem. */
function Target({
  label,
  when,
  amount,
}: {
  label: string;
  when?: string | null;
  amount: string;
}) {
  return (
    <div className="flex min-w-0 items-baseline justify-between gap-x-4 px-3.5 py-2.5 @min-[28rem]:block @min-[28rem]:py-3">
      <dt className="min-w-0 text-xs break-words text-ink/70">
        <Label label={label} when={when} />
      </dt>
      <dd className="shrink-0 text-[15px] font-semibold tabular-nums @min-[28rem]:mt-1 @min-[28rem]:text-base">
        {amount}
      </dd>
    </div>
  );
}

/** What to do about the change, and that nothing happens to the rank until spending is real. */
function Advice({ target }: { target: DualTarget }) {
  return (
    <>
      <Figures text={target.advice} /> {lifeEventText.target.reassurance}
    </>
  );
}

/** Gold's target today beside the one a life event brings, inside its step. */
export function AfterEventStrip({
  advice = false,
  ...props
}: Props & {
  /** Adds what to do about it, where nothing nearby says so already. */
  advice?: boolean;
}) {
  const target = useDualTarget(props);
  return (
    <div className="mt-3 overflow-hidden rounded-xl border border-line bg-card">
      <dl className="grid divide-y divide-line @min-[28rem]:grid-cols-2 @min-[28rem]:divide-x @min-[28rem]:divide-y-0">
        <Target label={target.todayLabel} amount={target.today} />
        <Target
          label={target.afterLabel}
          when={target.when}
          amount={target.after}
        />
      </dl>
      {advice && (
        <p className="border-t border-line bg-ink/[0.02] px-3.5 py-2.5 text-xs leading-relaxed text-ink/70 tabular-nums">
          <Advice target={target} />
        </p>
      )}
    </div>
  );
}

/** The same two targets on one line, under the reached ranks, where Gold's own row is folded away. */
export function AfterEventCallout(props: Props) {
  const target = useDualTarget(props);
  return (
    <div className="mt-2 flex items-start gap-3 rounded-2xl border border-line bg-card px-4 py-3.5 @min-[28rem]:px-5">
      <span aria-hidden className={iconTile}>
        <CalendarClock className="size-4" />
      </span>
      <div className="min-w-0 flex-1">
        <p className="text-sm leading-snug break-words text-ink/80 tabular-nums">
          {target.todayLabel}:{" "}
          <strong className="font-semibold text-ink">{target.today}</strong>
          {" · "}
          <Label label={target.afterLabel} when={target.when} />:{" "}
          <strong className="font-semibold text-ink">{target.after}</strong>
        </p>
        <p className="mt-1 text-xs leading-relaxed text-ink/70 tabular-nums">
          <Advice target={target} />
        </p>
      </div>
    </div>
  );
}
