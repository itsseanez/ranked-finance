import {
  BriefcaseBusiness,
  Calendar,
  SlidersHorizontal,
  Target,
  type LucideIcon,
} from "lucide-react";
import type { ReactNode } from "react";
import { Link } from "react-router";
import { categoryLook } from "@/components/category-icons";
import { Figures } from "@/components/Figures";
import { IconTile } from "@/components/IconTile";
import { accentButton } from "@/components/styles";
import { iconTile } from "@/features/plan/look";
import { optionsText as t } from "@/features/plan/options-text";
import { useCanEdit } from "@/lib/can-edit";
import { categorySpendingHref } from "@/lib/card-links";
import { messageFor } from "@/lib/errors";
import {
  useUpdateGoal,
  type CategorySpendView,
  type GoalOptionsView,
  type GoalUpdate,
  type PlanStep,
} from "@/lib/plan";

/** One way to make the goal work: what it takes, a quiet detail, and a button when one tap does it. */
function OptionRow({
  icon: Icon,
  title,
  detail,
  action,
  children,
}: {
  icon: LucideIcon;
  title: string;
  detail?: string;
  action?: ReactNode;
  children?: ReactNode;
}) {
  return (
    <li className="flex items-start gap-3 py-3.5 last:pb-0">
      <span aria-hidden className={iconTile}>
        <Icon className="size-4" />
      </span>
      <div className="flex min-h-9 min-w-0 flex-1 flex-wrap items-center justify-between gap-x-4 gap-y-2.5">
        {/* Too narrow for both, the button goes under the words instead of squeezing them. */}
        <div className="min-w-0 flex-1 basis-52">
          <p className="text-sm leading-snug text-ink/80 tabular-nums">
            <Figures
              text={title}
              strongClassName="font-semibold whitespace-nowrap text-ink"
            />
          </p>
          {detail && (
            <p className="mt-0.5 text-xs text-ink/70 tabular-nums">{detail}</p>
          )}
          {children}
        </div>
        {action}
      </div>
    </li>
  );
}

/** Where the spending is, each opening its transactions on Reports. */
function CategoryLinks({
  categories,
  currency,
}: {
  categories: CategorySpendView[];
  currency: string;
}) {
  if (categories.length === 0) return null;
  return (
    <>
      <p className="mt-0.5 text-xs text-ink/70">{t.categories}</p>
      <ul className="mt-2 flex flex-wrap gap-2">
        {categories.map((category) => (
          <li key={category.key} className="max-w-full">
            <Link
              to={categorySpendingHref(category.key ?? "", {
                range: "last_12_months",
              })}
              className="flex items-center gap-2 rounded-xl border border-line bg-card py-1 pr-3 pl-1 text-xs hover:border-ink/30 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent"
            >
              <IconTile
                picture={categoryLook(category.key).picture}
                size="sm"
              />
              <span className="min-w-0">
                <span className="font-medium">{category.name}</span>{" "}
                <span className="whitespace-nowrap text-ink/70 tabular-nums">
                  · {t.category(category.monthlyAmount, currency)}
                </span>
              </span>
            </Link>
          </li>
        ))}
      </ul>
    </>
  );
}

/**
 * What would make a goal that misses its date work, in the same order every time and with none of
 * them recommended. A later date or a smaller target is one tap; the other two are things to do.
 */
export function GoalOptionsPanel({
  step,
  options,
  currency,
  onApply,
}: {
  step: PlanStep;
  options: GoalOptionsView;
  currency: string;
  /** True as an option is sent; false when it fails, so the panel is staying. */
  onApply?: (applying: boolean) => void;
}) {
  const update = useUpdateGoal();
  const canEdit = useCanEdit();
  const { laterDate, smallerGoal, spendLess, extraShifts } = options;
  if (!laterDate && !smallerGoal && !spendLess && !extraShifts) return null;

  const applyButton = (label: string, change: GoalUpdate) => {
    if (!canEdit || !step.id) return null;
    const id = step.id;
    // Which of the two buttons is saving: the one whose field was sent.
    const saving =
      update.isPending &&
      Object.keys(change).every((field) => field in update.variables);
    return (
      <button
        type="button"
        className={`${accentButton} tabular-nums`}
        disabled={update.isPending}
        onClick={() => {
          onApply?.(true);
          update.mutate({ id, ...change }, { onError: () => onApply?.(false) });
        }}
      >
        {saving ? t.applying : label}
      </button>
    );
  };

  const later = laterDate && t.laterDate(laterDate, step.targetDate, currency);
  const smaller = smallerGoal && t.smallerGoal(smallerGoal, currency);
  const shifts = extraShifts && t.extraShifts(extraShifts, currency);
  return (
    <div className="mt-3 rounded-xl border border-line bg-[color-mix(in_srgb,var(--color-ink)_2%,var(--color-card))] p-3.5 @min-[28rem]:p-4">
      <h5 className="text-sm font-semibold">{t.heading}</h5>
      <p className="mt-0.5 text-xs text-ink/70">{t.helper}</p>
      <ul className="mt-3 divide-y divide-line border-t border-line">
        {later && (
          <OptionRow
            icon={Calendar}
            title={later.title}
            detail={later.detail}
            action={applyButton(later.apply, {
              targetDate: laterDate.projectedOn,
            })}
          />
        )}
        {smaller && (
          <OptionRow
            icon={Target}
            title={smaller.title}
            detail={smaller.detail}
            action={applyButton(smaller.apply, {
              targetAmount: smallerGoal.reachableAmount,
            })}
          />
        )}
        {spendLess && (
          <OptionRow
            icon={SlidersHorizontal}
            title={t.spendLess(spendLess, currency)}
          >
            <CategoryLinks
              categories={spendLess.categories ?? []}
              currency={currency}
            />
          </OptionRow>
        )}
        {shifts && (
          <OptionRow
            icon={BriefcaseBusiness}
            title={shifts.title}
            detail={shifts.detail}
          />
        )}
      </ul>
      {update.isError && (
        <p role="alert" className="mt-3 text-sm text-debt">
          {messageFor(update.error)}
        </p>
      )}
    </div>
  );
}
