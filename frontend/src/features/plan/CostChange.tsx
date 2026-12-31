import { ArrowDownRight, ArrowUpRight, Hourglass } from "lucide-react";
import { Figures } from "@/components/Figures";
import { accentButton, badge } from "@/components/styles";
import { lifeEventOf, lifeEventText } from "@/features/plan/life-events";
import { gainPill, iconTile, quietPill } from "@/features/plan/look";
import { text } from "@/features/plan/text";
import type { PlanStep } from "@/lib/plan";

const t = lifeEventText.card;

/** What the goal is: "Move out" with its icon for a life event, else "Personal goal". */
export function GoalBadge({ step }: { step: PlanStep }) {
  const event = lifeEventOf(step);
  const Icon = event?.icon;
  return (
    <span className={`${badge} border-accent/20 bg-accent-tint text-accent`}>
      {Icon && <Icon className="size-3 shrink-0" aria-hidden />}
      {event?.label ?? text.goals.badge}
    </span>
  );
}

/** "+$1,650/mo after Oct 2027": more spending is a plain fact, less is good news. */
export function CostChangePill({
  step,
  currency,
}: {
  step: PlanStep;
  currency: string;
}) {
  if (!step.monthlyCostChange) return null;
  const less = step.monthlyCostChange.startsWith("-");
  const Icon = less ? ArrowDownRight : ArrowUpRight;
  return (
    // Not quietPill, which never wraps: a very large change needs two lines on a small phone.
    <span
      className={
        less
          ? gainPill
          : `${badge} border-line bg-ink/[0.03] text-ink/75 tabular-nums`
      }
    >
      <Icon className="size-3 shrink-0" aria-hidden />
      {t.pill(step.monthlyCostChange, step.targetDate, currency)}
    </span>
  );
}

/**
 * After the event's date, while the plan still counts the estimate: until when, and a button to
 * go by real spending now.
 */
export function ActiveEstimate({
  step,
  currency,
  saving,
  onUseReal,
}: {
  step: PlanStep;
  currency: string;
  saving: boolean;
  /** Missing for a guest, who only reads. */
  onUseReal?: () => void;
}) {
  return (
    <div className="mt-3 flex items-start gap-3 rounded-xl border border-line bg-[color-mix(in_srgb,var(--color-ink)_2%,var(--color-card))] p-3.5">
      <span aria-hidden className={`${iconTile} hidden @min-[28rem]:grid`}>
        <Hourglass className="size-4" />
      </span>
      <div className="flex min-w-0 flex-1 flex-wrap items-center justify-between gap-x-4 gap-y-3">
        <div className="min-w-0 flex-1 basis-52">
          <h5 className="text-sm font-semibold">{t.activeHeading}</h5>
          <p className="mt-0.5 text-xs leading-relaxed text-ink/70 tabular-nums">
            <Figures
              text={t.activeBody(
                step.monthlyCostChange ?? "0",
                step.costChangeAutoRetiresOn,
                currency,
              )}
            />
          </p>
        </div>
        {onUseReal && (
          <button
            type="button"
            className={accentButton}
            disabled={saving}
            onClick={onUseReal}
          >
            {saving ? t.saving : t.useReal}
          </button>
        )}
      </div>
    </div>
  );
}

/** Once real spending has taken over, by hand or by itself, and since when. */
export function RetiredEstimate({ step }: { step: PlanStep }) {
  const since = step.costChangeRetiredOn ?? step.costChangeAutoRetiresOn;
  return (
    <p className="mt-3 flex flex-wrap items-center gap-x-2 gap-y-1 text-xs text-ink/70 tabular-nums">
      <span className={quietPill}>{t.retired}</span>
      {since && <span>{t.since(since)}</span>}
    </p>
  );
}
