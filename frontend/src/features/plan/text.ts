import { formatMoney } from "@/lib/money";
import type { PlanStep, PlanView } from "@/lib/plan";
import { days, plain, projectionPhrase, rankText } from "@/lib/rank-text";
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
};

/** The status word, with the percent for the step you're on: "Now · 82%". */
function status(step: PlanStep): string {
  const word = statuses[step.status ?? ""] ?? "";
  return step.status === "now" && step.percent != null
    ? `${word} · ${step.percent}%`
    : word;
}

const noPace = "Not at your current pace";

/**
 * When the step is done at the current pace, "Around Dec 8" or "Around May, 2027", or "Not at your
 * current pace"; null when there's nothing to go on (or it's done).
 */
function date(step: PlanStep, today: Date, timeZone: string): string | null {
  if (step.projection === "no_pace") return noPace;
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

/** "$1,900 a month", and where it comes from; or why there is no number yet. */
function free(plan: PlanView): { amount: string; source: string } | null {
  if (plan.freePerMonth == null) return null;
  const currency = plan.currency ?? "USD";
  const money = (v: string | undefined) => formatMoney(v ?? "0", currency);
  const months = plan.months ?? 0;
  return {
    amount: `${money(plan.freePerMonth)} a month`,
    source: `${money(plan.income)} income − ${money(plan.expenses)} expenses, average of ${months} ${months === 1 ? "month" : "months"}`,
  };
}

/** Every piece of UI text for the Plan page. */
export const text = {
  title: "Your plan",
  subtitle:
    "Rank steps are built from your accounts and stay in ladder order. Add personal goals anywhere between them.",
  addGoal: "Add a personal goal",
  loading: "Loading…",
  loadFailed: "Your plan couldn't be loaded.",
  routeHeading: "Your route up the ladder",
  allDone: "Every rank is reached. Add a personal goal to keep going.",
  reached: {
    line: (names: string[]) =>
      `Reached: ${new Intl.ListFormat(undefined, { style: "long", type: "conjunction" }).format(names)}`,
    show: "Show finished steps",
    hide: "Hide finished steps",
  },
  goals: {
    heading: "Personal goals",
    badge: "Personal goal",
    by: (month: string) => `By ${month}`,
    notReachable: "Not reachable at this pace",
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
      amount: "Target amount",
      date: "Target date (optional)",
      account: "Keep it in (optional)",
      accountHint: "Its balance counts toward the goal.",
      noAccount: "No particular account",
      unavailableAccount: (name: string) => `${name} (no longer available)`,
      where: "Where in your plan",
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
    locked: "Locked in order",
    title,
    detail,
    status,
    date,
    recoveryTag,
    part,
    unlocks,
    progress: (title: string) => `Progress on ${title}`,
    done: "Done",
    route: {
      legend: (title: string) => `How to handle: ${title}`,
      payOff: "Pay it off",
      buildCover: "Build the cover",
    },
  },
  payoffOrder: {
    legend: (rank: string) => `Payoff order for ${rank}`,
    highestApr: "Highest APR first",
    smallestBalance: "Smallest balance first",
  },
  how: {
    heading: "How steps are made",
    lead: "Each rank becomes one step per action, using your real accounts: one step per debt, one per savings target.",
    order:
      "When a rank has two or more debts, pick the order: highest APR first saves the most interest, smallest balance first gets a quicker win.",
    locked:
      "Rank steps can't be moved or removed. When an account changes (a new card, a paid-off loan), the steps update on their own.",
  },
  free: {
    heading: "Free for your plan",
    amounts: free,
    none: "Needs 2 months of history",
    note: "It goes to your first unfinished step each month, then on to the next.",
  },
  rankGoal: (rank: RankView, currency: string) =>
    capital(rankText.goal(rank, currency)),
};
