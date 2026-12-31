import { formatDate, formatShortMonth } from "@/lib/money";
import type { ExtraPay, PlanStep, WorkMoreDate } from "@/lib/plan";
import { rankName, stepTitle, type StepContext } from "@/lib/plan-text";
import { plural } from "@/lib/rank-text";

/** How a source pays. The flags mirror the server's IncomeType. */
type PayType = {
  key: string;
  label: string;
  /** The amount changes from one payday to the next. */
  variable: boolean;
  /** Picking up more shifts lets the app estimate extra-shift pay from a paycheck. */
  extraWork: boolean;
  /** Shows the extra shift or session pay field without opening the disclosure button. */
  showExtraField: boolean;
  /** False when extra-work pay does not apply to this pay type at all (per diem). */
  allowsExtraWork: boolean;
};

export const payTypes: PayType[] = [
  {
    key: "salary",
    label: "Salary",
    variable: false,
    extraWork: false,
    showExtraField: false,
    allowsExtraWork: true,
  },
  {
    key: "hourly",
    label: "Hourly",
    variable: true,
    extraWork: true,
    showExtraField: true,
    allowsExtraWork: true,
  },
  {
    key: "tips",
    label: "Tips",
    variable: true,
    extraWork: true,
    showExtraField: true,
    allowsExtraWork: true,
  },
  {
    key: "per_diem",
    label: "Per diem",
    variable: true,
    extraWork: false,
    showExtraField: false,
    allowsExtraWork: false,
  },
  {
    key: "gig",
    label: "Gig work",
    variable: true,
    extraWork: false,
    showExtraField: true,
    allowsExtraWork: true,
  },
  {
    key: "commission",
    label: "Commission",
    variable: true,
    extraWork: false,
    showExtraField: false,
    allowsExtraWork: true,
  },
  {
    key: "other",
    label: "Other",
    variable: true,
    extraWork: false,
    showExtraField: false,
    allowsExtraWork: true,
  },
];

export const isGig = (typeKey: string | undefined) => typeKey === "gig";

/** A type this build doesn't know reads as Other. */
export const payType = (key: string | undefined): PayType =>
  payTypes.find((t) => t.key === key) ?? payTypes[payTypes.length - 1];

type Schedule = {
  key: string;
  label: string;
  /** The paydays every month is sure to have (the server's PaySchedule). */
  perMonth: number;
  /** The most working days one payday covers, for the server's shift estimate (SteadyPay). */
  workDays: number;
  /** Follows an amount: "$4,600 every 2 weeks". */
  every: string;
};

export const schedules: Schedule[] = [
  {
    key: "weekly",
    label: "Weekly",
    perMonth: 4,
    workDays: 5,
    every: "every week",
  },
  {
    key: "biweekly",
    label: "Every 2 weeks",
    perMonth: 2,
    workDays: 10,
    every: "every 2 weeks",
  },
  {
    key: "semimonthly",
    label: "Twice a month",
    perMonth: 2,
    workDays: 11,
    every: "twice a month",
  },
  {
    key: "monthly",
    label: "Monthly",
    perMonth: 1,
    workDays: 22,
    every: "every month",
  },
  {
    key: "irregular",
    label: "Irregular",
    perMonth: 1,
    workDays: 22,
    every: "counted once a month",
  },
];

export const schedule = (key: string | undefined): Schedule =>
  schedules.find((s) => s.key === key) ?? schedules[schedules.length - 1];

/** An API amount ("4600.50") as whole cents, read digit by digit so nothing is ever rounded. */
export function toCents(amount: string | undefined): number {
  const [whole = "0", cents = ""] = (amount ?? "0").split(".");
  const sign = whole.startsWith("-") ? -1 : 1;
  return (
    sign *
    (Math.abs(Number(whole)) * 100 + Number(cents.padEnd(2, "0").slice(0, 2)))
  );
}

/** Whole cents as an API amount: 920050 -> "9200.50". */
export function fromCents(cents: number): string {
  const size = Math.abs(cents);
  const rest = String(size % 100).padStart(2, "0");
  return `${cents < 0 ? "-" : ""}${Math.floor(size / 100)}.${rest}`;
}

/** What the plan would count on each month: only the paydays every month is sure to have. */
export const steadyMonthly = (amount: string, scheduleKey: string): string =>
  fromCents(toCents(amount) * schedule(scheduleKey).perMonth);

/** The server's estimate of one extra shift from the planned pay, in whole dollars, at least 1. */
export function estimatedShift(amount: string, scheduleKey: string): string {
  const days = schedule(scheduleKey).workDays;
  const dollars = Math.floor((2 * toCents(amount) + 100 * days) / (200 * days));
  return fromCents(Math.max(1, dollars) * 100);
}

/** The active sources' monthly pay, split into fixed and variable. */
export function payMix(
  sources: { type?: string; monthlyAmount?: string; active?: boolean }[],
) {
  const sum = (variable: boolean) =>
    sources
      .filter((s) => s.active && payType(s.type).variable === variable)
      .reduce((cents, s) => cents + toCents(s.monthlyAmount), 0);
  const [fixed, variable] = [sum(false), sum(true)];
  const total = fixed + variable;
  return {
    fixed: fromCents(fixed),
    variable: fromCents(variable),
    /** Fixed pay's share of the bar, 0 to 100. */
    fixedShare: total > 0 ? (fixed / total) * 100 : 0,
    both: fixed > 0 && variable > 0,
  };
}

/** Where the shaded range starts and ends on its rail, so the rail shows on both sides of it. */
export const RANGE_START = 8;
export const RANGE_END = 92;

/** An amount's place on the range rail, in percent. One outside the range sits at its nearer end. */
export function rangePosition(
  amount: string | undefined,
  low: string | undefined,
  high: string | undefined,
): number {
  const [at, from, to] = [amount, low, high].map(toCents);
  if (to <= from) return (RANGE_START + RANGE_END) / 2;
  const share = Math.max(0, Math.min(1, (at - from) / (to - from)));
  return RANGE_START + share * (RANGE_END - RANGE_START);
}

/** Whether a source or a suggestion has a range worth drawing or naming. */
export const hasRange = (low: string | undefined, high: string | undefined) =>
  low != null && high != null && toCents(low) !== toCents(high);

/** An API amount as someone would type it: "4600.00" -> "4,600". parseMoneyInput reads it back. */
export function editableAmount(amount: string | undefined): string {
  if (!amount) return "";
  const [whole, cents = ""] = amount.split(".");
  const grouped = whole.replace(/\B(?=(\d{3})+$)/g, ",");
  return Number(cents) === 0 ? grouped : `${grouped}.${cents}`;
}

/** The currency's own sign, for the front of an amount field. */
export const currencySign = (currency: string) =>
  new Intl.NumberFormat(undefined, {
    style: "currency",
    currency,
    currencyDisplay: "narrowSymbol",
  })
    .formatToParts(0)
    .find((part) => part.type === "currency")?.value ?? "";

const count = (n: number) => new Intl.NumberFormat().format(n);
const dayCount = (n: number) => `${count(n)} ${plural(n, "day", "days")}`;

/** One thing the extra pay did, and the plan step it is about when that needs naming. */
export type Impact = { rank?: string; line: string; detail?: string };

/**
 * What the extra pay bought: the next rank's days, then Step 1's when they say something the rank's
 * don't (a goal, a step of another rank, or one of several steps). With no day saved, where the
 * money goes. Empty when the route is finished.
 */
export function extraPayImpact(
  extra: ExtraPay,
  step: PlanStep | undefined,
  context: StepContext,
): Impact[] {
  const impacts: Impact[] = [];
  const rankDays = extra.rankDaysCloser ?? 0;
  const stepDays = extra.stepDaysCloser ?? 0;
  const place = step?.number ?? 1;
  const detail = step ? stepTitle(step, context) : undefined;
  if (extra.rank && rankDays > 0)
    impacts.push({
      rank: extra.rank,
      line: `Pulled ${rankName(extra.rank, context.ladder)} ${dayCount(rankDays)} closer`,
    });
  const sameAsRank =
    impacts.length > 0 &&
    step?.rank === extra.rank &&
    (step?.partCount ?? 1) <= 1;
  if (step && stepDays > 0 && !sameAsRank)
    impacts.push({
      line: `Pulled Step ${place} closer by ${dayCount(stepDays)}`,
      detail,
    });
  if (impacts.length === 0 && step)
    impacts.push({ line: `Flows straight to Step ${place}`, detail });
  return impacts;
}

/** A target's date before and after the extra shifts. */
export type DateChange = {
  /** The date as things are; null when there is no change to show. */
  from: string | null;
  to: string;
  /** "2 months sooner", "Unlocks a date"; null when neither has a date. */
  badge: string | null;
  sooner: boolean;
};

const NO_DATE = "No date yet";
/** Under the shortest calendar month a month alone can mislead, so days show. */
const NEAR_CHANGE = 28;

/**
 * How the extra shifts move one date, or null when there isn't enough to say. A change under a month
 * reads in days, a longer one in the calendar months its two dates are apart.
 */
export function dateChange(
  before: WorkMoreDate | undefined,
  after: WorkMoreDate | undefined,
): DateChange | null {
  const from = before?.projection === "projected" ? before.projectedOn : null;
  const to = after?.projection === "projected" ? after.projectedOn : null;
  const month = (date: string) => formatShortMonth(date.slice(0, 7));
  if (!to)
    return after?.projection === "no_pace"
      ? { from: null, to: NO_DATE, badge: null, sooner: false }
      : null;
  if (!from)
    return {
      from: NO_DATE,
      to: month(to),
      badge: "Unlocks a date",
      sooner: true,
    };
  const days = after?.daysSooner ?? 0;
  const months = after?.monthsSooner ?? 0;
  if (days <= 0)
    return { from: null, to: month(to), badge: "Same date", sooner: false };
  return days < NEAR_CHANGE || months < 1
    ? {
        from: formatDate(from),
        to: formatDate(to),
        badge: `${dayCount(days)} sooner`,
        sooner: true,
      }
    : {
        from: month(from),
        to: month(to),
        badge: `${count(months)} ${plural(months, "month", "months")} sooner`,
        sooner: true,
      };
}

/** Step 1 gets its own dates when it isn't simply the way to the next rank. */
export const hasOwnTarget = (
  step: PlanStep | undefined,
  rank: string | undefined,
): step is PlanStep =>
  step != null && (step.kind === "goal" || step.rank !== rank);

/** Why some months pay more than the plan counts on. */
function extraNote(typeKey: string, scheduleKey: string): string {
  const months =
    scheduleKey === "weekly"
      ? "months with a 5th paycheck"
      : scheduleKey === "biweekly"
        ? "months with a 3rd paycheck"
        : null;
  const periods =
    typeKey === "tips"
      ? "high-tip periods"
      : payType(typeKey).variable
        ? "bigger paydays"
        : null;
  const reasons = [months, periods].filter((r): r is string => r != null);
  if (reasons.length === 0)
    return "Anything above this counts as extra pay toward Step 1.";
  const list = new Intl.ListFormat("en-US", { type: "conjunction" }).format(
    reasons,
  );
  return `${list.replace(/^./, (c) => c.toUpperCase())} count as extra pay toward Step 1.`;
}

/** Every piece of UI text about income: Settings, its dialogs, and the Plan page's income cards. */
export const incomeText = {
  title: "Income",
  subtitle:
    "The pay your plan counts on every month. Anything above it is extra that moves you up faster.",
  add: "Add income source",
  loading: "Loading your income…",
  loadFailed: "Your income couldn't be loaded.",
  retry: "Try again",
  fixed: "Fixed",
  variable: "Variable",
  /** "Fixed" or "Variable", the cue beside a type. */
  steadiness: (typeKey: string | undefined) =>
    payType(typeKey).variable ? "Variable" : "Fixed",
  typeLabel: (key: string | undefined) => payType(key).label,
  scheduleLabel: (key: string | undefined) => schedule(key).label,
  perPeriod: (amount: string, scheduleKey: string | undefined) =>
    `${amount} ${schedule(scheduleKey).every}`,
  perMonth: "a month",
  perMonthShort: "/mo",
  summary: {
    heading: "Steady pay",
    none: "Not set up yet",
    noneActive: "No active sources",
    fallback:
      "Until a source is active, your plan averages the pay that came in over recent months.",
    counts: (active: number, paused: number) =>
      [
        `${count(active)} active ${plural(active, "source", "sources")}`,
        paused > 0 ? `${count(paused)} paused` : null,
      ]
        .filter(Boolean)
        .join(" · "),
    planLink: "Used by your Plan",
  },
  proposals: {
    heading: "Detected from your deposits",
    lead: "Confirm the ones that are pay. Nothing changes until you do.",
    deposits: (n: number, last: string | null) =>
      `${count(n)} ${plural(n, "deposit", "deposits")}${last ? ` · Last on ${last}` : ""}`,
    suggested: "Suggested steady pay",
    landsIn: "Lands in",
    review: "Review & confirm",
    reviewLabel: (name: string) => `Review & confirm ${name}`,
    dismiss: "Dismiss",
    dismissLabel: (name: string) => `Dismiss ${name}`,
  },
  range: {
    low: "Low",
    steady: "Steady",
    average: "Average",
    high: "High",
    between: (low: string, high: string) => `Ranges ${low} to ${high}`,
  },
  list: {
    heading: "Income sources",
    paused: "Paused",
    notCounted: "Not counted while paused",
    shift: (amount: string, estimated: boolean, typeKey?: string) =>
      isGig(typeKey)
        ? `${amount}/session`
        : estimated
          ? `~${amount}/shift est.`
          : `${amount}/shift`,
    menu: (name: string) => `More for ${name}`,
    edit: "Edit",
    pause: "Pause",
    resume: "Resume",
    delete: "Delete",
  },
  empty: {
    title: "Tell your plan how you get paid",
    body: "Add a paycheck, tips, or gig work. Your plan will count on your steady pay, and treat anything above it as extra toward Step 1.",
    guestTitle: "No income sources yet",
    guestBody:
      "Your household's plan averages the pay that came in over recent months.",
  },
  remove: {
    title: (name: string) => `Delete ${name}?`,
    body: "Your plan stops counting on this pay. The deposits and accounts stay as they are.",
    confirm: "Delete source",
    enterHint: "to delete",
  },
  dialog: {
    addTitle: "Add income source",
    editTitle: "Edit income source",
    confirmTitle: "Confirm income source",
    name: "Name",
    namePlaceholder: "e.g., Main job, weekend shifts",
    type: "How it pays",
    schedule: "How often it lands",
    amount: "Pay per paycheck",
    amountIrregular: "Pay to count on each month",
    amountPlaceholder: "2,300",
    amountHint: (variable: boolean) =>
      variable
        ? "What a slower payday brings, after taxes."
        : "What lands in your account, after taxes.",
    steady: "Monthly steady pay",
    steadyEmpty: "Enter an amount to see what your plan will count on.",
    steadyMath: (scheduleKey: string, amount: string) => {
      const n = schedule(scheduleKey).perMonth;
      return scheduleKey === "irregular"
        ? "Counted once a month"
        : `${n} ${plural(n, "paycheck", "paychecks")}/mo × ${amount}`;
    },
    extraNote,
    range: "Typical pay range",
    rangeHint: "What a slow payday and a good one bring. Optional.",
    rangeLow: "Typical low",
    rangeHigh: "Typical high",
    shift: (typeKey?: string) =>
      isGig(typeKey)
        ? "Typical extra gig / session pay"
        : "Typical extra shift pay",
    shiftHint: (estimate: string | null, typeKey?: string) =>
      estimate
        ? `Leave it blank to use our estimate of ${estimate} a shift.`
        : isGig(typeKey)
          ? "What one extra gig or session brings. Optional. Turns on Work more on your Plan."
          : "Shows how extra shifts move your dates. Optional.",
    more: (range: boolean) =>
      range ? "Add a pay range or extra shift pay" : "Add extra shift pay",
    account: "Deposited to (optional)",
    noAccount: "No particular account",
    unavailableAccount: (name: string | undefined) =>
      `${name ?? "Current account"} (no longer available)`,
    earner: "Whose pay it is (optional)",
    noEarner: "No one in particular",
    unknownEarner: "Someone no longer in the household",
    matched: "Deposits from this payer will be matched to this source.",
    add: "Add source",
    save: "Save",
    confirm: "Confirm source",
    enterHint: "to save",
    nameRequired: "Enter a name.",
    amountRequired: "Enter an amount above zero, like 2,300.",
    rangeAmount: "Enter an amount, like 1,800.",
    rangeBoth: "Enter both ends, or leave both blank.",
    rangeOrder: "The low end can't be above the high end.",
  },
  /** "How you get paid", under Free for your plan. */
  paid: {
    heading: "How you get paid",
    manage: "Manage income",
    view: "View income",
    more: (n: number) => `+${count(n)} more`,
    steadyPill: "Steady pay",
    historyPill: "History avg",
    setUp: "Set up steady pay",
    setUpBody: "Plan on what a slower month brings, so your dates hold up.",
    historyBody: "Averaged from the pay that came in.",
  },
  extraPay: {
    label: "extra pay",
    periods: {
      current_month: "This month",
      last_month: "Last month",
    } as Record<string, string>,
    comparison: (earned: string, steady: string) =>
      `${earned} came in vs. ${steady} steady`,
  },
  workMore: {
    heading: "Work more, rank up sooner",
    legend: (typeKey?: string) =>
      isGig(typeKey) ? "Extra sessions a week" : "Extra shifts a week",
    option: (n: number, typeKey?: string) =>
      isGig(typeKey) ? `+${n}` : `+${n} ${plural(n, "shift", "shifts")}`,
    optionLabel: (n: number, typeKey?: string) =>
      isGig(typeKey) ? `+${n} ${plural(n, "session", "sessions")}` : undefined,
    from: (name: string) => `from ${name}`,
    now: "Now",
    withShifts: (typeKey?: string) =>
      isGig(typeKey) ? "With sessions" : "With shifts",
    noDates: "Dates show here once your plan has enough history.",
    basis: (shift: string, typeKey?: string) =>
      isGig(typeKey) ? `Based on ${shift}/session` : `Based on ${shift}/shift`,
    estimated: "(estimated)",
    edit: "Edit",
    editLabel: (typeKey?: string) =>
      isGig(typeKey)
        ? "Edit extra session pay in Settings"
        : "Edit shift pay in Settings",
  },
};
