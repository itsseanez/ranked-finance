import { ArrowRight, TrendingUp } from "lucide-react";
import { Figures } from "@/components/Figures";
import { RankCrest } from "@/components/RankCrest";
import { extraPayImpact, incomeText } from "@/features/plan/income-text";
import { quietPill } from "@/features/plan/look";
import type { StepContext } from "@/features/plan/text";
import { formatMoney } from "@/lib/money";
import { findPlanStep, type PlanView } from "@/lib/plan";
import { rankLook } from "@/lib/ranks";

const t = incomeText.extraPay;

/** Pay above the steady amount, and what it bought: the days it pulled the next rank closer. */
export function ExtraPayCard({
  plan,
  context,
}: {
  plan: PlanView;
  context: StepContext;
}) {
  const extra = plan.extraPay;
  // While the cash-flow guard blocks the plan, money can't flow to Step 1 (which isn't a money step).
  if (!extra || plan.cashFlowBlocked) return null;
  const money = (v: string | undefined) =>
    formatMoney(v ?? "0", context.currency);
  const impacts = extraPayImpact(
    extra,
    findPlanStep(plan, extra.stepId),
    context,
  );
  const period = t.periods[extra.period ?? ""];
  return (
    <section
      aria-labelledby="extra-pay"
      // The tint is mixed into the card color, so the card stays raised off the page in dark mode.
      className="rounded-2xl border border-gain/30 bg-[color-mix(in_srgb,var(--color-gain)_5%,var(--color-card))] p-5"
    >
      <div className="flex items-center justify-between gap-3">
        <span
          aria-hidden
          className="grid size-9 shrink-0 place-items-center rounded-xl border border-gain/30 bg-gain/[0.08] text-gain-strong"
        >
          <TrendingUp className="size-4" />
        </span>
        {period && <span className={quietPill}>{period}</span>}
      </div>
      <h2
        id="extra-pay"
        className="mt-3 flex flex-wrap items-baseline gap-x-1.5"
      >
        <span className="text-2xl font-bold tracking-tight text-gain-strong tabular-nums">
          +{money(extra.extraAmount)}
        </span>{" "}
        <span className="text-sm font-medium text-ink/80">{t.label}</span>
      </h2>
      <p className="mt-0.5 text-sm text-ink/70 tabular-nums">
        <Figures
          text={t.comparison(
            money(extra.earnedIncome),
            money(extra.steadyMonthly),
          )}
        />
      </p>
      {impacts.length > 0 && (
        <ul className="mt-4 divide-y divide-gain/20 rounded-xl border border-gain/25 bg-card">
          {impacts.map(({ rank, line, detail }) => (
            <li key={line} className="flex items-center gap-2.5 px-3 py-2.5">
              {rank ? (
                <RankCrest
                  rank={rank}
                  size="sm"
                  look={rankLook(
                    context.ladder.find((r) => r.key === rank),
                    context.ladder,
                  )}
                />
              ) : (
                <span
                  aria-hidden
                  className="grid size-7 shrink-0 place-items-center text-gain-strong"
                >
                  <ArrowRight className="size-4" />
                </span>
              )}
              <div className="min-w-0">
                <p className="text-sm font-semibold text-ink tabular-nums">
                  {line}
                </p>
                {detail && (
                  <p className="mt-0.5 text-xs text-ink/70 tabular-nums">
                    {detail}
                  </p>
                )}
              </div>
            </li>
          ))}
        </ul>
      )}
    </section>
  );
}
