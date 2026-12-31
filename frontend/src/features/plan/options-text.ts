import {
  formatDate,
  formatMoney,
  formatMonthList,
  formatShortMonth,
  wholeMoney,
} from "@/lib/money";
import type {
  ExtraShiftsOptionView,
  LaterDateOptionView,
  SmallerGoalOptionView,
  SpendLessOptionView,
} from "@/lib/plan";
import { plural } from "@/lib/rank-text";

const month = (isoDate: string | undefined) =>
  isoDate ? formatShortMonth(isoDate.slice(0, 7)) : "";

const perMonth = (amount: string) => `${amount}/mo`;

/** UI text for "Spend less than you bring in", the first step while spending is above income. */
export const spendLessText = {
  heading: "Cash flow",
  requiredFirst: "Required first",
  body: (months: string[]) =>
    `${months.length > 0 ? `In ${formatMonthList(months)}` : "Lately"}, spending topped earned income. Your other steps wait until cash flow is positive.`,
  gap: "Monthly gap",
  spending: "Avg spending",
  income: "Avg earned income",
  perMonth: "/mo",
  categories: "Biggest spending categories",
  share: (percent: number) => `${percent}%`,
  /** Read after the share, where the bar shows it: "28% of spending". */
  ofSpending: "of spending",
  report: "Open cash flow report",
};

/** A later date in the month the goal was already due needs its day, or it reads as no change. */
function laterDay(option: LaterDateOptionView, targetDate: string | undefined) {
  const on = option.projectedOn ?? "";
  const sameMonth = on.slice(0, 7) === targetDate?.slice(0, 7);
  return { sameMonth, day: sameMonth ? formatDate(on) : month(on) };
}

/** UI text for the options under a goal that misses its date. */
export const optionsText = {
  heading: "Ways to make this work",
  helper: "Pick what fits. A later date or smaller target is a valid plan.",
  applying: "Updating…",
  laterDate: (
    option: LaterDateOptionView,
    targetDate: string | undefined,
    currency: string,
  ) => {
    const { sameMonth, day } = laterDay(option, targetDate);
    const later = option.monthsLater ?? 1;
    return {
      title: `Reach ${formatMoney(option.targetAmount ?? "0", currency)} by ${day}`,
      detail: sameMonth
        ? "Later that month at current pace"
        : `+${later} ${plural(later, "month", "months")} at current pace`,
      apply: `Use ${day}`,
    };
  },
  smallerGoal: (option: SmallerGoalOptionView, currency: string) => {
    const amount = formatMoney(option.reachableAmount ?? "0", currency);
    return {
      title: `Save ${amount} by ${month(option.targetDate)}`,
      detail: "Reachable at your current pace",
      apply: `Use ${amount}`,
    };
  },
  spendLess: (option: SpendLessOptionView, currency: string) =>
    `Spend ${perMonth(formatMoney(option.monthlyReduction ?? "0", currency))} less to hit ${month(option.targetDate)}`,
  /** Over the category links, naming what they are: somewhere to look, not something to cut. */
  categories: "Good places to look first",
  category: (amount: string | undefined, currency: string) =>
    perMonth(wholeMoney(amount, currency)),
  extraShifts: (option: ExtraShiftsOptionView, currency: string) => {
    const shifts = option.extraShiftsPerWeek ?? 1;
    const added = perMonth(formatMoney(option.addedMonthly ?? "0", currency));
    const unit =
      option.sourceType === "gig"
        ? plural(shifts, "session a week reaches", "sessions a week reach")
        : plural(shifts, "shift a week reaches", "shifts a week reach");
    return {
      title: `${shifts} extra ${unit} it by ${month(option.projectedOn)}`,
      detail: `+${added}${option.sourceName ? ` from ${option.sourceName}` : ""}${option.estimated ? " (estimated)" : ""}`,
    };
  },
};
