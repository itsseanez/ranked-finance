import { ArrowRight } from "lucide-react";
import { useState, type ReactNode } from "react";
import { Link } from "react-router";
import { RankCrest } from "@/components/RankCrest";
import { SegmentedControl } from "@/components/SegmentedControl";
import { card } from "@/components/styles";
import {
  dateChange,
  hasOwnTarget,
  incomeText,
  type DateChange,
} from "@/features/plan/income-text";
import { gainPill, quietPill, smallLink } from "@/features/plan/look";
import { text, type StepContext } from "@/features/plan/text";
import { useCanEdit } from "@/lib/can-edit";
import { formatMoney } from "@/lib/money";
import { findPlanStep, type PlanView } from "@/lib/plan";
import { rankName } from "@/lib/plan-text";
import { rankLook } from "@/lib/ranks";

const t = incomeText.workMore;

/** One target's date as things are, then with the extra shifts, and what that saves. */
function Change({
  name,
  mark,
  afterLabel,
  change,
}: {
  name: string;
  mark?: ReactNode;
  afterLabel: string;
  change: DateChange;
}) {
  return (
    <li className="p-3.5">
      <div className="flex flex-wrap items-center gap-2">
        {mark}
        <p className="min-w-0 flex-1 text-sm leading-snug font-semibold">
          {name}
        </p>
        {change.badge && (
          <span
            className={`shrink-0 whitespace-nowrap ${change.sooner ? gainPill : quietPill}`}
          >
            {change.badge}
          </span>
        )}
      </div>
      <dl className="mt-2.5 flex flex-wrap items-end gap-x-2.5 gap-y-2 tabular-nums">
        {change.from && (
          <>
            <div className="min-w-0">
              <dt className="text-xs text-ink/70">{t.now}</dt>
              <dd className="mt-0.5 text-sm whitespace-nowrap text-ink/70">
                {change.from}
              </dd>
            </div>
            <ArrowRight
              className="mb-[3px] size-3.5 shrink-0 text-ink/60"
              aria-hidden
            />
          </>
        )}
        <div className="min-w-0">
          <dt className="text-xs text-ink/70">{afterLabel}</dt>
          <dd className="mt-0.5 text-sm font-semibold whitespace-nowrap">
            {change.to}
          </dd>
        </div>
      </dl>
    </li>
  );
}

/**
 * "Work more, rank up sooner": what one, two, or three extra shifts a week do to the plan's dates.
 * The server sends all three at once, so switching between them is instant.
 */
export function WorkMoreCard({
  plan,
  context,
}: {
  plan: PlanView;
  context: StepContext;
}) {
  const canEdit = useCanEdit();
  const [shifts, setShifts] = useState("1");
  const work = plan.workMore;
  const scenarios = work?.scenarios ?? [];
  const scenario =
    scenarios.find((s) => String(s.extraShifts) === shifts) ?? scenarios[0];
  if (!work || !scenario) return null;

  const money = (v: string | undefined) =>
    formatMoney(v ?? "0", context.currency);
  const step = findPlanStep(plan, work.stepId);
  const rankChange = work.rank
    ? dateChange(work.baselineRank, scenario.rank)
    : null;
  const stepChange = hasOwnTarget(step, work.rank)
    ? dateChange(work.baselineStep, scenario.step)
    : null;
  const sourceType = work.sourceType;
  const legend = t.legend(sourceType);
  const afterLabel = t.withShifts(sourceType);
  return (
    <section aria-labelledby="work-more" className={`${card} p-5`}>
      <h2 id="work-more" className="text-[15px] font-semibold tracking-tight">
        {t.heading}
      </h2>
      <p aria-hidden className="mt-3 text-xs text-ink/70">
        {legend}
      </p>
      <SegmentedControl
        className="mt-1.5 w-full"
        legend={legend}
        value={String(scenario.extraShifts)}
        onChange={setShifts}
        options={scenarios.map((s) => {
          const n = s.extraShifts ?? 0;
          return {
            value: String(s.extraShifts),
            label: t.option(n, sourceType),
            ariaLabel: t.optionLabel(n, sourceType),
          };
        })}
      />
      <div aria-live="polite">
        <p className="mt-4 flex flex-wrap items-baseline gap-x-2 gap-y-0.5">
          <span className="text-2xl font-bold tracking-tight text-gain-strong tabular-nums">
            +{money(scenario.addedMonthly)}
            <span className="text-sm font-semibold">
              {incomeText.perMonthShort}
            </span>
          </span>
          {work.sourceName && (
            <span className="min-w-0 text-sm text-ink/70">
              {t.from(work.sourceName)}
            </span>
          )}
        </p>
        {rankChange || stepChange ? (
          <ul className="mt-3 divide-y divide-line rounded-xl border border-line bg-ink/[0.02]">
            {rankChange && (
              <Change
                name={rankName(work.rank, context.ladder)}
                mark={
                  <RankCrest
                    rank={work.rank ?? null}
                    size="sm"
                    look={rankLook(
                      context.ladder.find((r) => r.key === work.rank),
                      context.ladder,
                    )}
                  />
                }
                afterLabel={afterLabel}
                change={rankChange}
              />
            )}
            {stepChange && step && (
              <Change
                name={text.step.title(step, context)}
                afterLabel={afterLabel}
                change={stepChange}
              />
            )}
          </ul>
        ) : (
          <p className="mt-3 text-sm text-ink/70">{t.noDates}</p>
        )}
      </div>
      <p className="mt-3 flex flex-wrap items-center gap-x-1.5 text-xs text-ink/70 tabular-nums">
        <span>{t.basis(money(work.shiftPay), sourceType)}</span>
        {work.estimated && <span>{t.estimated}</span>}
        {canEdit && (
          <>
            <span aria-hidden>·</span>
            <Link
              to="/settings/income"
              aria-label={t.editLabel(sourceType)}
              className={smallLink}
            >
              {t.edit}
            </Link>
          </>
        )}
      </p>
    </section>
  );
}
