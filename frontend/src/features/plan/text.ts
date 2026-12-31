import { isCostChangeOnly, lifeEventText } from "@/features/plan/life-events";
import { formatMoney } from "@/lib/money";
import type { PlanStep, PlanView } from "@/lib/plan";
import {
  days,
  percentOf,
  plain,
  plural,
  projectionPhrase,
  rankText,
} from "@/lib/rank-text";
import {
  capital,
  rankName,
  stepTitle as title,
  type StepContext,
} from "@/lib/plan-text";
import { shortUpTo, type RankView } from "@/lib/ranks";

export type { StepContext };

/** Why a step has no number yet, by the server's code. */
const lockedReasons: Record<string, string> = {
  needs_spending_history:
    "Needs more history to work out your monthly expenses",
};

/** The step's own numbers, before the money it gets each month. */
function facts(step: PlanStep, currency: string): string[] {
  const money = (v: string) => formatMoney(v, currency);
  const apr = step.apr ? `${plain(step.apr)}% APR` : null;
  const left = step.current ? `${money(step.current)} left` : null;
  if (step.lockedReason && lockedReasons[step.lockedReason])
    return [lockedReasons[step.lockedReason]];
  switch (step.action) {
    case "add_account":
      return ["Link a bank or add an account by hand"];
    case "choose_emergency_fund":
      return [
        "Mark the savings account that holds it: on its page, choose Edit details",
      ];
    case "save_emergency_fund":
    case "build_cover": {
      if (!step.current) return [];
      // A build-cover step's account is the loan; the fund is named only on its own step.
      const fund =
        step.action === "save_emergency_fund" && step.accountName
          ? step.accountName
          : "your emergency fund";
      const saved = `${money(step.current)} saved in ${fund}`;
      // The step you're on also says how far is left.
      const togo =
        step.status === "now" && step.target
          ? `${money(minus(step.target, step.current))} to go`
          : null;
      return [saved, togo].filter((s): s is string => s != null);
    }
    case "pay_off_debt":
      return [left, apr].filter((s): s is string => s != null);
    case "enter_apr":
      return [left, "add it in the account's details"].filter(
        (s): s is string => s != null,
      );
    case "covered":
      return ["Covered: keeping it is your choice", left, apr].filter(
        (s): s is string => s != null,
      );
    case "reach_livable":
      return step.current ? [`${money(step.current)} today`] : [];
    case "goal": {
      if (isCostChangeOnly(step)) return [lifeEventText.card.costOnly];
      const target = step.target ? money(step.target) : null;
      if (step.current && target) {
        const where = step.accountName ? ` in ${step.accountName}` : "";
        return [`${money(step.current)} of ${target}${where}`];
      }
      return target ? [`${target} target`] : [];
    }
    default:
      return [];
  }
}

/** Whole-cent subtraction, so a difference never goes through float rounding. */
function minus(target: string, current: string) {
  const cents =
    Math.round(Number(target) * 100) - Math.round(Number(current) * 100);
  return (Math.max(0, cents) / 100).toFixed(2);
}

/** The line under the title: "$8,450 left · 6.9% APR". */
function detail(step: PlanStep, { currency }: StepContext): string {
  return facts(step, currency).join(" · ");
}

const statuses: Record<string, string> = {
  now: "Now",
  next: "Next",
  later: "Later",
  not_started: "Not started",
  done: "Done",
  waiting: "Waiting",
  // Where a cost change with nothing to save for stands, in place of the server's "later".
  upcoming: "Upcoming",
  active: "Estimate active",
};

/** The status to show: a cost change with nothing to save for goes by its date until it's done. */
function statusKey(step: PlanStep): string {
  return (
    (isCostChangeOnly(step) && step.status !== "done"
      ? step.costChangeState
      : null) ??
    step.status ??
    ""
  );
}

/** The status word, with the percent for the step you're on: "Now · 82%". */
function status(step: PlanStep): string {
  const word = statuses[step.status ?? ""] ?? "";
  return step.status === "now" && step.percent != null
    ? `${word} · ${step.percent}%`
    : word;
}

/** The status word alone, for pills sitting beside a progress bar. */
function statusWord(step: PlanStep): string {
  return statuses[statusKey(step)] ?? "";
}

const noPace = "Not at your current pace";
const waiting = "Waiting until cash flow is positive";

/**
 * When the step is done at the current pace, "Around Dec 8" or "Around May, 2027", or "Not at your
 * current pace"; what it's waiting for while spending is above income; null when there's nothing to
 * go on (or it's done).
 */
function date(step: PlanStep, today: Date, timeZone: string): string | null {
  if (step.projection === "no_pace") return noPace;
  if (step.projection === "waiting") return waiting;
  const phrase = projectionPhrase(
    { projection: step.projection, projectedOn: step.projectedOn },
    today,
    timeZone,
  );
  return phrase ? capital(phrase) : null;
}

/**
 * "Keeps Gold · 9 days left" while a rank's grace period runs, "Earns back Gold" after a drop. It
 * names `recoveryRank`, the rank kept or earned back, which can sit above the step's own rank. When
 * that rank needs more than this step, finishing it isn't enough: "Needed for Gold · 9 days left".
 */
function recoveryTag(step: PlanStep, ladder: RankView[]): string | null {
  const rank = rankName(step.recoveryRank ?? step.rank, ladder);
  const enough =
    (step.partCount ?? 1) <= 1 &&
    shortUpTo(ladder, step.recoveryRank ?? step.rank).every(
      (r) => r.key === step.rank,
    );
  if (step.recovery === "keeps")
    return `${enough ? "Keeps" : "Needed for"} ${rank} · ${days(step.daysLeft ?? 0)} left`;
  if (step.recovery === "earns_back")
    return `${enough ? "Earns back" : "Needed to earn back"} ${rank}`;
  return null;
}

/** "1 of 2" for a rank with several steps, or null for a rank with one. */
function part(step: PlanStep): string | null {
  const count = step.partCount ?? 0;
  return count > 1 ? `${step.partIndex} of ${count}` : null;
}

/** "Unlocks Platinum · 1 of 2", or "Unlocks Gold" for a rank with one step. */
function unlocks(step: PlanStep, ladder: RankView[]): string {
  const name = rankName(step.rank, ladder);
  const place = part(step);
  return place ? `Unlocks ${name} · ${place}` : `Unlocks ${name}`;
}

export type FreeSummary = {
  amount: string;
  perMonth: string;
  income: string;
  expenses: string;
  monthsLabel: string;
  positive: boolean;
  negative: boolean;
  /** Decorative share (0–100) for the income vs. expenses bar; 0 when income isn't positive. */
  expenseShare: number;
};

/** "$1,900", its income and expenses breakdown, and averaging window; null without history. */
function free(plan: PlanView): FreeSummary | null {
  if (plan.freePerMonth == null) return null;
  const currency = plan.currency ?? "USD";
  const money = (v: string | undefined) => formatMoney(v ?? "0", currency);
  const months = plan.months ?? 0;
  const freeValue = Number(plan.freePerMonth);
  const incomeValue = Number(plan.income ?? "0");
  const expensesValue = Number(plan.expenses ?? "0");
  const expenseShare =
    incomeValue > 0
      ? Math.max(0, Math.min(100, (expensesValue / incomeValue) * 100))
      : 0;
  return {
    amount: money(plan.freePerMonth),
    perMonth: "a month",
    income: money(plan.income),
    expenses: money(plan.expenses),
    // Steady pay is planned, not averaged: only the expenses come from past months.
    monthsLabel:
      plan.incomeMode === "steady"
        ? `Expenses averaged over ${months} complete ${plural(months, "month", "months")}`
        : `Average of ${months} complete ${plural(months, "month", "months")}`,
    positive: freeValue > 0,
    negative: freeValue < 0,
    expenseShare,
  };
}

/** Every piece of UI text for the Plan page. */
export const text = {
  title: "Your plan",
  subtitle:
    "Rank steps are built from your accounts and stay in ladder order. Add personal goals anywhere between them.",
  addGoal: "Add a personal goal",
  loading: "Loading your plan…",
  loadFailed: "Your plan couldn't be loaded.",
  retry: "Try again",
  routeHeading: "Your route up the ladder",
  routeCount: (steps: number) =>
    `${steps} ${plural(steps, "step", "steps")} left`,
  allDoneHeading: "Every rank is reached",
  allDone: "Every rank is reached. Add a personal goal to keep going.",
  growthNote: (growth: string) =>
    `Projected dates for Diamond through Legend assume ${percentOf(growth)}% a year investment return, after inflation.`,
  reached: {
    line: (names: string[]) =>
      `Reached: ${new Intl.ListFormat(undefined, { style: "long", type: "conjunction" }).format(names)}`,
    ofTotal: (reached: number, total: number) =>
      `${reached} of ${total} ${plural(total, "rank", "ranks")}`,
    show: "Show steps",
    hide: "Hide steps",
  },
  goals: {
    heading: "Personal goals",
    badge: "Personal goal",
    by: (month: string) => `By ${month}`,
    targetLabel: (month: string) => `Target ${month}`,
    onTrack: "On track",
    notReachable: "Not reachable at this pace",
    dragHint: "Drag to reorder",
    emptyPrompt: {
      title: "Have a milestone coming up?",
      body: "Add a personal goal between any two ranks to see how it affects your dates.",
    },
    handle: (name: string) => `Move ${name}`,
    menu: (name: string) => `More for ${name}`,
    edit: "Edit",
    moveUp: "Move up",
    moveDown: "Move down",
    delete: "Delete",
    /** Where a gap sits: "after Gold", or "before every rank". */
    where: (rankName: string | null) =>
      rankName ? `after ${rankName}` : "before every rank",
    dropHere: (where: string) => `Drop here to move it ${where}`,
    releaseHere: (where: string) => `Release to move it ${where}`,
    moveFailed: "That goal couldn't be moved. Try again.",
    drag: {
      instructions:
        "To move a goal, press Space to pick it up. Use the arrow keys to move it, Space to drop it, or Escape to cancel.",
      start: (name: string) => `Picked up ${name}.`,
      over: (name: string, where: string, place: number, count: number) =>
        `${name} is ${where}, ${place} of ${count}.`,
      outside: (name: string) => `${name} isn't over a gap between ranks.`,
      drop: (name: string, where: string) => `${name} dropped ${where}.`,
      cancel: (name: string) =>
        `Moving cancelled. ${name} is back where it was.`,
    },
    remove: {
      title: (name: string) => `Delete ${name}?`,
      body: "The goal leaves your plan. Your accounts and their money stay as they are.",
      confirm: "Delete goal",
      /** The hint row's Enter key, with focus on Delete goal: "Enter to delete". */
      enterHint: "to delete",
    },
    dialog: {
      addTitle: "Add a personal goal",
      editTitle: "Edit personal goal",
      name: "Name",
      namePlaceholder: "e.g., Move-out fund, wedding, new car",
      amount: "Target amount",
      amountPlaceholder: "5,000",
      date: "Target date (optional)",
      account: "Keep it in (optional)",
      accountHint: "Its balance counts toward the goal.",
      accountOption: (name: string, balance?: string, currency?: string) =>
        balance != null && currency
          ? `${name} · ${formatMoney(balance, currency)}`
          : name,
      noAccount: "No particular account",
      unavailableAccount: (name: string) => `${name} (no longer available)`,
      where: "Where in your plan",
      whereHint: "Goals placed ahead of a rank shift its projected date.",
      before: "Before everything",
      after: (rankName: string) => `After ${rankName}`,
      add: "Add goal",
      save: "Save",
      /** The hint row's Enter key: "Enter to save". */
      enterHint: "to save",
      nameRequired: "Enter a name.",
      amountRequired: "Enter an amount, like 5,000.",
    },
  },
  step: {
    locked: "Locked",
    recoveryBadge: "Recovery",
    title,
    detail,
    status,
    statusKey,
    statusWord,
    date,
    recoveryTag,
    part,
    unlocks,
    progress: (title: string) => `Progress on ${title}`,
    percent: (value: number) => `${value}%`,
    done: "Done",
    actions: {
      addAccount: "Add an account",
      chooseEmergencyFund: "Choose in Accounts",
      enterApr: "Enter APR",
      viewAccount: (name: string) => `View ${name}`,
    },
    route: {
      label: "Low-rate loan option",
      legend: (title: string) => `How to handle: ${title}`,
      payOff: "Pay it off",
      buildCover: "Build the cover",
      helper:
        "Pay off the balance, or grow your emergency fund beyond Gold to cover it and keep the loan.",
    },
  },
  payoffOrder: {
    legend: (rank: string) => `Payoff order for ${rank}`,
    highestApr: "Highest APR",
    smallestBalance: "Smallest balance",
    hint: (order: string) =>
      order === "smallest_balance"
        ? "Gets a quicker win"
        : "Saves the most interest",
  },
  how: {
    heading: "How steps are made",
    builtTitle: "Built from real accounts",
    builtBody:
      "Each rank becomes one step per action: one per debt, one per savings target.",
    lockedTitle: "Locked in ladder order",
    lockedBody:
      "Rank steps can't be moved or removed. They update on their own as balances change.",
    orderTitle: "Choose payoff order",
    orderBody:
      "With two or more debts in a rank, pick highest APR first to save interest or smallest balance for quicker wins.",
    goalsTitle: "Flexible personal goals",
    goalsBody:
      "Drag personal goals between any two rank groups to see how they shift your projected dates.",
  },
  free: {
    heading: "Free for your plan",
    amounts: free,
    incomeLabel: "Monthly income",
    expensesLabel: "Monthly expenses",
    cashFlowLink: "Cash flow",
    none: "Needs 2 months of history",
    noneNote:
      "Once two complete months are tracked, your monthly surplus and step dates will appear here.",
    frozenNote:
      "Spending meets or exceeds income, so money steps show no projected date until cash flow is positive.",
    /** Before and after the link to Step 1, while spending is above income. */
    blocked: {
      before: "Paused while spending exceeds income. ",
      link: "Step 1",
      after: " shows where the gap is.",
    },
    note: "Flows to Step 1 each month, then rolls to the next.",
  },
  rankGoal: (rank: RankView, currency: string) =>
    capital(rankText.goal(rank, currency)),
};
