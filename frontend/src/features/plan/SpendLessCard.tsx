import { ChevronRight, LockKeyhole, Scale } from "lucide-react";
import { Link } from "react-router";
import { categoryLook } from "@/components/category-icons";
import { IconTile } from "@/components/IconTile";
import { badge, textLink } from "@/components/styles";
import { spendLessText as t } from "@/features/plan/options-text";
import { StatusPill, StepNumber } from "@/features/plan/StepCard";
import { text, type StepContext } from "@/features/plan/text";
import {
  categorySpendingHref,
  planStepId,
  type CategorySpendingPeriod,
} from "@/lib/card-links";
import { formatMoney, wholeMoney } from "@/lib/money";
import type {
  CategoryAmountView,
  PlanSection,
  PlanStep,
  SpendingGuardView,
} from "@/lib/plan";

/** A monthly average in the strip. The words name it, so the gap's color is never the only sign. */
function Stat({
  label,
  amount,
  tone = "",
}: {
  label: string;
  amount: string;
  tone?: string;
}) {
  return (
    <div className="flex min-w-0 flex-wrap items-baseline justify-between gap-x-3 gap-y-0.5 @min-[28rem]:block">
      <dt className="text-xs text-ink/70">{label}</dt>
      <dd
        className={`text-[15px] font-semibold tabular-nums @min-[28rem]:mt-1 @min-[28rem]:text-base ${tone}`}
      >
        {amount}
        <span className="text-xs font-medium">{t.perMonth}</span>
      </dd>
    </div>
  );
}

/** First day of the first triggering month through the last day of the last one (YYYY-MM-DD). */
function monthsPeriod(months: string[]): CategorySpendingPeriod | undefined {
  const first = months[0];
  const last = months.at(-1);
  if (!first || !last) return undefined;
  const [year, month] = last.split("-").map(Number);
  if (!year || !month) return undefined;
  const lastDay = String(
    new Date(Date.UTC(year, month, 0)).getUTCDate(),
  ).padStart(2, "0");
  return { from: `${first}-01`, to: `${last}-${lastDay}` };
}

/** One category, opening its transactions on Reports: picture, name, share as a bar, average. */
function CategoryRow({
  category,
  currency,
  period,
}: {
  category: CategoryAmountView;
  currency: string;
  period?: CategorySpendingPeriod;
}) {
  const share = category.sharePercent ?? 0;
  return (
    <li>
      <Link
        to={categorySpendingHref(category.key ?? "", period)}
        className="group -mx-2 flex items-center gap-3 rounded-xl px-2 py-2 hover:bg-ink/[0.02] focus-visible:outline-2 focus-visible:-outline-offset-2 focus-visible:outline-accent"
      >
        <IconTile picture={categoryLook(category.key).picture} />
        <span className="min-w-0 flex-1">
          <span className="flex items-baseline justify-between gap-x-3">
            <span className="min-w-0 text-sm font-medium">{category.name}</span>{" "}
            <span className="shrink-0 text-sm font-semibold tabular-nums">
              {wholeMoney(category.monthlyAmount, currency)}
              <span className="text-xs font-medium text-ink/70">
                {t.perMonth}
              </span>
            </span>
          </span>{" "}
          <span className="mt-1 flex items-center gap-3">
            <span aria-hidden className="h-1 min-w-0 flex-1">
              <span
                className="block h-full min-w-1 rounded-full bg-accent-line"
                style={{ width: `${share}%` }}
              />
            </span>
            <span className="min-w-8 shrink-0 text-right text-xs text-ink/70 tabular-nums">
              {t.share(share)} <span className="sr-only">{t.ofSpending}</span>
            </span>
          </span>
        </span>
        <ChevronRight
          className="size-4 shrink-0 text-ink/50 transition-transform group-hover:translate-x-0.5 motion-reduce:transition-none"
          aria-hidden
        />
      </Link>
    </li>
  );
}

/** The step's numbers. Spending against income isn't progress toward a target, so there's no bar. */
function Guard({
  guard,
  currency,
}: {
  guard: SpendingGuardView;
  currency: string;
}) {
  const money = (v: string | undefined) => formatMoney(v ?? "0", currency);
  const categories = guard.topCategories ?? [];
  const period = monthsPeriod(guard.months ?? []);
  return (
    <>
      <dl className="mt-4 grid gap-3 rounded-xl border border-line bg-ink/[0.02] p-3.5 @min-[28rem]:grid-cols-3">
        <Stat
          label={t.gap}
          amount={formatMoney(guard.monthlyGap ?? "0", currency, {
            debt: true,
          })}
          tone="text-warn"
        />
        <Stat label={t.spending} amount={money(guard.averageExpenses)} />
        <Stat label={t.income} amount={money(guard.averageIncome)} />
      </dl>
      {categories.length > 0 && (
        <>
          <h5 className="mt-5 text-sm font-semibold">{t.categories}</h5>
          <ul className="mt-1.5">
            {categories.map((category) => (
              <CategoryRow
                key={category.key}
                category={category}
                currency={currency}
                period={period}
              />
            ))}
          </ul>
        </>
      )}
    </>
  );
}

function SpendLessStep({
  step,
  context,
}: {
  step: PlanStep;
  context: StepContext;
}) {
  const guard = step.spendingGuard;
  return (
    <li
      id={step.number != null ? planStepId(step.number) : undefined}
      tabIndex={step.number != null ? -1 : undefined}
      aria-current={step.status === "now" ? "step" : undefined}
      className="rank-row-warn-stripe scroll-mt-4 px-4 py-4 focus:outline-none @min-[28rem]:px-5 @min-[28rem]:py-5"
    >
      <div className="flex items-start gap-3">
        <StepNumber step={step} />
        <div className="flex min-w-0 flex-1 flex-wrap items-start justify-between gap-x-3 gap-y-1.5 pt-0.5">
          <h4 className="min-w-0 flex-1 basis-40 text-[16px] leading-snug font-semibold tracking-tight">
            {text.step.title(step, context)}
          </h4>
          <StatusPill step={step} />
        </div>
      </div>
      <div className="@min-[28rem]:pl-11">
        <p className="mt-2 text-sm leading-relaxed text-ink/70">
          {t.body(guard?.months ?? [])}
        </p>
        {guard && <Guard guard={guard} currency={context.currency} />}
        <p className="mt-4 border-t border-line pt-4">
          <Link to="/reports?tab=cash_flow" className={textLink}>
            {t.report}
          </Link>
        </p>
      </div>
    </li>
  );
}

/**
 * "Spend less than you bring in", ahead of everything while spending is above income: the gap, the
 * two averages behind it, and the biggest categories to open on Reports. Locked, like a rank step.
 */
export function SpendLessCard({
  section,
  context,
}: {
  section: PlanSection;
  context: StepContext;
}) {
  return (
    <section
      aria-labelledby="cash-flow-step"
      className="overflow-hidden rounded-2xl border border-warn/40 bg-card"
    >
      <div className="rank-row-warn flex items-center gap-3 border-b border-warn/25 px-4 py-3.5 @min-[28rem]:px-5 @min-[28rem]:py-4">
        <span
          aria-hidden
          className="grid size-9 shrink-0 place-items-center rounded-xl border border-warn/30 bg-card text-warn"
        >
          <Scale className="size-4" />
        </span>
        <div className="flex min-w-0 flex-wrap items-center gap-x-2 gap-y-1">
          <h3
            id="cash-flow-step"
            className="text-[17px] leading-snug font-semibold tracking-tight"
          >
            {t.heading}
          </h3>
          <span
            className={`${badge} border-line bg-card whitespace-nowrap text-ink/70`}
          >
            <LockKeyhole className="size-3" aria-hidden />
            {text.step.locked}
          </span>
          <span
            className={`${badge} border-warn/45 bg-card whitespace-nowrap text-warn`}
          >
            {t.requiredFirst}
          </span>
        </div>
      </div>
      <ol>
        {(section.steps ?? []).map((step) => (
          <SpendLessStep key={step.id} step={step} context={context} />
        ))}
      </ol>
    </section>
  );
}
