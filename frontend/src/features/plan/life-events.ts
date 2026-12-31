import {
  Baby,
  Briefcase,
  Car,
  Flag,
  Heart,
  Home,
  type LucideIcon,
} from "lucide-react";
import {
  editableAmount,
  fromCents,
  toCents,
} from "@/features/plan/income-text";
import { formatDate, formatMoney, formatShortMonth } from "@/lib/money";
import type { AfterEventTargetView, PlanStep, PlanView } from "@/lib/plan";

/** The server's LifeEventPreset keys. */
export type LifeEventKey =
  "custom" | "move_out" | "new_car" | "baby" | "wedding" | "new_job";

/** Whether an event adds to monthly spending or takes from it. */
export type CostDirection = "adds" | "reduces";

export type LifeEventPreset = {
  key: LifeEventKey;
  /** The goal's name to start from, and the badge on its card. */
  label: string;
  /** What fits a narrow tile, when the label doesn't. */
  shortLabel?: string;
  icon: LucideIcon;
  /** What to save before it, as an API amount; "0.00" for a blank start. */
  oneTime: string;
  /** What it adds to a month's spending; "0.00" for nothing. */
  monthly: string;
  /** What the amounts stand for, once they are formatted; null for a blank start. */
  assumes: ((oneTime: string, monthly: string) => string) | null;
};

export const lifeEventPresets: LifeEventPreset[] = [
  {
    key: "custom",
    label: "Custom goal",
    shortLabel: "Custom",
    icon: Flag,
    oneTime: "0.00",
    monthly: "0.00",
    assumes: null,
  },
  {
    key: "move_out",
    label: "Move out",
    icon: Home,
    oneTime: "4500.00",
    monthly: "1650.00",
    assumes: (oneTime, monthly) =>
      `Assumes ${oneTime} for a deposit, first month's rent, moving, and basics, then ${monthly}/mo for rent and utilities.`,
  },
  {
    key: "new_car",
    label: "New car",
    icon: Car,
    oneTime: "5000.00",
    monthly: "550.00",
    assumes: (oneTime, monthly) =>
      `Assumes ${oneTime} for a down payment, tax, and tags, then ${monthly}/mo for the payment, insurance, and upkeep.`,
  },
  {
    key: "baby",
    label: "Baby",
    icon: Baby,
    oneTime: "3500.00",
    monthly: "1200.00",
    assumes: (oneTime, monthly) =>
      `Assumes ${oneTime} for a nursery, gear, and hospital costs you pay yourself, then ${monthly}/mo for childcare and supplies.`,
  },
  {
    key: "wedding",
    label: "Wedding",
    icon: Heart,
    oneTime: "15000.00",
    monthly: "0.00",
    assumes: (oneTime) =>
      `Assumes ${oneTime} for the venue, food, and attire, with no monthly change after it.`,
  },
  {
    key: "new_job",
    label: "New job",
    icon: Briefcase,
    oneTime: "1000.00",
    monthly: "0.00",
    assumes: (oneTime) =>
      `Assumes ${oneTime} for relocation, a commute, or a wardrobe. Add a monthly change if your costs shift.`,
  },
];

export const lifeEventPreset = (
  key: string | null | undefined,
): LifeEventPreset | undefined => lifeEventPresets.find((p) => p.key === key);

/** What a preset puts in the form, as someone would type it. A nothing stays blank. */
export type EventFill = {
  name: string;
  amount: string;
  cost: string;
  direction: CostDirection;
};

export const blankFill: EventFill = {
  name: "",
  amount: "",
  cost: "",
  direction: "adds",
};

const typed = (amount: string) =>
  toCents(amount) === 0 ? "" : editableAmount(amount);

export function presetFill(key: LifeEventKey): EventFill {
  const preset = lifeEventPreset(key);
  if (!preset || preset.key === "custom") return blankFill;
  return {
    name: preset.label,
    amount: typed(preset.oneTime),
    cost: typed(preset.monthly),
    direction: "adds",
  };
}

/**
 * The form after switching presets. A field changes only when it is blank or still holds what the
 * last preset put there, so nothing someone typed is lost. The cost and its direction go together.
 */
export function refill(
  form: EventFill,
  last: EventFill,
  next: EventFill,
): EventFill {
  const keeps = (now: string, was: string) => now.trim() !== "" && now !== was;
  const keepsCost =
    keeps(form.cost, last.cost) ||
    (form.cost.trim() !== "" && form.direction !== last.direction);
  return {
    name: keeps(form.name, last.name) ? form.name : next.name,
    amount: keeps(form.amount, last.amount) ? form.amount : next.amount,
    cost: keepsCost ? form.cost : next.cost,
    direction: keepsCost ? form.direction : next.direction,
  };
}

/** A typed amount with its direction as the API's signed change: "1200.00" reduces -> "-1200.00". */
export const signedCostChange = (
  amount: string,
  direction: CostDirection,
): string =>
  fromCents(
    direction === "reduces"
      ? -Math.abs(toCents(amount))
      : Math.abs(toCents(amount)),
  );

/** A saved change as the form's two fields. */
export function editableCostChange(
  change: string | undefined,
): Pick<EventFill, "cost" | "direction"> {
  const cents = toCents(change ?? undefined);
  return {
    cost: cents === 0 ? "" : editableAmount(fromCents(Math.abs(cents))),
    direction: cents < 0 ? "reduces" : "adds",
  };
}

/** An event with nothing to save for: it only changes monthly spending. */
export const isCostChangeOnly = (step: PlanStep): boolean =>
  step.kind === "goal" && step.target != null && toCents(step.target) === 0;

/** The event a goal is, for its badge; null for a plain personal goal. */
export function lifeEventOf(
  step: PlanStep,
): { label: string; icon: LucideIcon } | null {
  const preset = lifeEventPreset(step.eventPreset);
  if (preset && preset.key !== "custom") return preset;
  return toCents(step.monthlyCostChange ?? undefined) !== 0
    ? { label: lifeEventText.badge, icon: Flag }
    : null;
}

export type EventPreview = {
  spendingBefore: string;
  spendingAfter: string;
  freeBefore: string;
  freeAfter: string;
  /** Nothing is left for the plan after the event. */
  tight: boolean;
};

/**
 * A month's spending and what is free for the plan, today and with the change in it, worked out as
 * the server does: spending never drops below nothing. Null without a change, or while either
 * average is unknown.
 */
export function eventPreview(
  plan: Pick<PlanView, "income" | "expenses" | "freePerMonth">,
  change: string | null,
): EventPreview | null {
  if (change === null || plan.income == null || plan.expenses == null)
    return null;
  const delta = toCents(change);
  if (delta === 0) return null;
  const income = toCents(plan.income);
  const before = toCents(plan.expenses);
  const after = Math.max(0, before + delta);
  const freeAfter = income - after;
  return {
    spendingBefore: fromCents(before),
    spendingAfter: fromCents(after),
    // Today's figure as the page shows it: nothing while spending is above income.
    freeBefore: plan.freePerMonth ?? fromCents(income - before),
    freeAfter: fromCents(freeAfter),
    tight: freeAfter <= 0,
  };
}

/** Today in the household's time zone, as the API writes a date ("2027-10-01"). */
export function isoDay(today: Date, timeZone: string): string {
  const parts = new Intl.DateTimeFormat("en-US", {
    timeZone,
    year: "numeric",
    month: "2-digit",
    day: "2-digit",
  }).formatToParts(today);
  const part = (type: string) => parts.find((p) => p.type === type)?.value;
  return `${part("year")}-${part("month")}-${part("day")}`;
}

/** First day of the month after 2 complete calendar months past the event date ("2027-01-01"). */
export function autoRetiresOn(isoDate: string): string | null {
  const match = /^(\d{4})-(\d{2})-\d{2}$/.exec(isoDate);
  if (!match) return null;
  const totalMonths = Number(match[1]) * 12 + Number(match[2]) - 1 + 3;
  const year = Math.floor(totalMonths / 12);
  const month = String((totalMonths % 12) + 1).padStart(2, "0");
  return `${year}-${month}-01`;
}

/**
 * Whether saving the goal with `date` keeps a retired cost-change estimate retired on the server,
 * matching PlanService and PlanGoal.isCostChangeRetired.
 */
export function staysRetired(
  step: PlanStep | undefined,
  date: string,
  todayIso: string,
): boolean {
  if (step?.costChangeState !== "retired") return false;
  if (!date || date === step.targetDate) return true;
  if (step.costChangeRetiredOn != null) return date <= todayIso;
  const retires = autoRetiresOn(date);
  return retires != null && retires <= todayIso;
}

/** "+$1,650/mo" or "-$1,200/mo". */
export function costChangeAmount(change: string, currency: string): string {
  const amount = formatMoney(change, currency);
  return `${toCents(change) > 0 ? "+" : ""}${amount}/mo`;
}

const month = (isoDate: string) => formatShortMonth(isoDate.slice(0, 7));

/** Gold's two targets in words: today's, and the one after the events. */
export type DualTarget = {
  todayLabel: string;
  today: string;
  afterLabel: string;
  /** The event's month, "(Oct 2027)", kept on one line; null for several events. */
  when: string | null;
  after: string;
  higher: boolean;
  /** What to do about it. */
  advice: string;
};

export function dualTarget(
  step: PlanStep,
  after: AfterEventTargetView,
  {
    currency,
    rank,
    today,
  }: { currency: string; rank: string; /** An API date. */ today: string },
): DualTarget {
  const now = formatMoney(step.target ?? "0", currency);
  const next = formatMoney(after.target ?? "0", currency);
  const several = (after.eventCount ?? 1) > 1;
  const higher = toCents(after.target) > toCents(step.target ?? undefined);
  const covered =
    step.current != null && toCents(step.current) >= toCents(after.target);
  const upcoming = after.eventDate != null && after.eventDate > today;
  const when = after.eventDate ? month(after.eventDate) : "";
  const advice = !higher
    ? `The target comes down once your spending does. Until then, ${rank} still asks for ${now}.`
    : covered
      ? "Your emergency fund already covers the higher target."
      : !upcoming
        ? `Build toward ${next} as your spending goes up.`
        : several
          ? `Build toward ${next}. Your first event is in ${when}.`
          : `Build toward ${next} before ${when}, so you're ready when spending goes up.`;
  return {
    todayLabel: `${rank} today`,
    today: now,
    afterLabel: several
      ? "After planned events"
      : `After ${after.eventName ?? "this event"}`,
    when: !several && when ? `(${when})` : null,
    after: next,
    higher,
    advice,
  };
}

/** Every piece of UI text about life events: the goal dialog, goal cards, and Gold's two targets. */
export const lifeEventText = {
  /** A goal with a monthly cost change that isn't one of the presets. */
  badge: "Life event",
  presets: {
    legend: "Life event preset",
    blank: "Start blank, or pick an event to fill in typical amounts.",
    editing: "Optional. Picking one fills in what you haven't set yourself.",
    editable: "Change any number to fit your plans.",
  },
  /** The date's label once the goal changes monthly spending. */
  eventDate: "Event date",
  eventDateRequired: "Enter the date the monthly cost changes.",
  amountHint: "Enter 0 if there's nothing to save for.",
  amountRequired: "Enter an amount, or 0 if there's nothing to save for.",
  amountOrCost: "Enter an amount above zero, or a monthly cost change.",
  cost: {
    label: "Expected monthly cost change (optional)",
    direction: "Which way monthly spending moves",
    adds: "Adds (+)",
    addsLabel: "Adds to spending (+)",
    reduces: "Reduces (-)",
    reducesLabel: "Reduces spending (-)",
    hint: "Your plan counts it from the event date on.",
    placeholder: "1,650",
    perMonth: "/mo",
    invalid: "Enter an amount, like 1,650.",
    negative: "Leave out the minus sign and choose Reduces instead.",
  },
  preview: {
    heading: "After this event",
    spending: "Monthly spending",
    free: "Free for your plan",
    from: "from",
    to: "to",
    note: "Compared with your averages today. Your rank only changes once real spending does.",
    tight:
      "This leaves nothing free for your plan, so your steps would pause until income is above spending again.",
  },
  card: {
    /** "+$1,650/mo after Oct 2027" */
    pill: (change: string, date: string | undefined, currency: string) =>
      `${costChangeAmount(change, currency)}${date ? ` after ${month(date)}` : ""}`,
    costOnly: "Monthly cost change only",
    from: (date: string) => `From ${formatDate(date)}`,
    activeHeading: "Your estimate still counts",
    activeBody: (
      change: string,
      retiresOn: string | undefined,
      currency: string,
    ) =>
      `Your plan uses ${costChangeAmount(change, currency)}${retiresOn ? ` until ${formatDate(retiresOn)}` : " for now"}, which gives real spending time to show up and take over.`,
    useReal: "Use real spending now",
    saving: "Updating…",
    retired: "Real spending active",
    since: (date: string) => `Since ${formatDate(date)}`,
    restore: "Restore estimate",
  },
  target: {
    reassurance: "Your rank only changes once real spending shows up.",
  },
};
