import { connectionHref } from "@/lib/connection-link";
import { formatMoney, wholeMoney } from "@/lib/money";
import {
  belowOwnBar,
  shortUpTo,
  type AtRiskView,
  type ProgressView,
  type RankView,
} from "@/lib/ranks";

/** "8.000" -> "8", "0.15" -> "15" (as a share), so the numbers read like words. */
export const plain = (value: string | undefined) => String(Number(value ?? 0));
export const percentOf = (share: string | undefined) =>
  String(Math.round(Number(share ?? 0) * 100));
export const plural = (n: number, one: string, many: string) =>
  n === 1 ? one : many;

/** Whole-cent subtraction, so a money difference never goes through float rounding. */
function minus(target: string, current: string) {
  const cents =
    Math.round(Number(target) * 100) - Math.round(Number(current) * 100);
  return (Math.max(0, cents) / 100).toFixed(2);
}

const lockedReasons: Record<string, string> = {
  choose_emergency_fund: "Choose your emergency fund account",
  enter_apr: "Enter the APR on your debt",
  needs_spending_history:
    "Needs more history to work out your monthly expenses",
  reconnect_account: "Reconnect your bank so this can be checked",
};

/** A hint's wording and the actions beside it. The link goes to the account the hint is about. */
export type HintText = {
  text: string;
  linkLabel: string;
  /** Adds the "I don't own my home" button, which answers the residence question. */
  offersNoHome?: boolean;
};

/** Things a user can do to make a rank's number more accurate, by the server's hint code. */
const hints: Record<string, HintText> = {
  choose_primary_residence: {
    text: "Which property do you live in? Your rank leaves your home out and counts the equity in your other property.",
    linkLabel: "Choose your home",
    offersNoHome: true,
  },
  link_rental_loan: {
    text: "A mortgage isn't linked to a property. Link each mortgage to its property so your rank counts only your equity.",
    linkLabel: "Link a loan",
  },
};

export const noHomeLabel = "I don't own my home";

/** The hint for a rank, or null when the server sent none (or a code this build doesn't know). */
export const rankHint = (rank: RankView): HintText | null =>
  (rank.hint && hints[rank.hint]) || null;

/** What a rank asks for, in words, from the numbers the server sent. */
export function goal(rank: RankView, currency: string): string {
  const p = rank.params ?? {};
  const money = (v: string | undefined) => formatMoney(v ?? "0", currency);
  switch (rank.key) {
    case "iron":
      return "add your first account";
    case "bronze":
      return `save ${money(p.emergencyFund)} in your emergency fund`;
    case "silver":
      return `pay off debt over ${plain(p.maxApr)}% APR`;
    case "gold":
      return `grow your emergency fund to ${p.spendingMonths} months of expenses${p.target ? ` (${money(p.target)})` : ""}`;
    case "platinum":
      return "pay off debt besides your mortgage";
    case "diamond":
    case "master":
    case "grandmaster":
    case "legend":
      return `save ${p.spendingMultiple === "1" ? "a year" : `${p.spendingMultiple} years`} of expenses${p.target ? ` (${money(p.target)})` : ""}`;
    default:
      return rank.name ?? "";
  }
}

/**
 * What a rank's target amount is measured in. Diamond to Legend count cash, retirement, and rental
 * equity as well as investments, so theirs is "saved", never "invested".
 */
const where = (rank: RankView) =>
  rank.key === "bronze" || rank.key === "gold"
    ? "in your emergency fund"
    : "saved";

/** Where you stand on one measure: "$8,200 of $10,000 in your emergency fund". */
export function status(
  rank: RankView,
  progress: ProgressView,
  currency: string,
  format: (amount: string, currency: string) => string = formatMoney,
): string {
  const money = (v: string | undefined) => format(v ?? "0", currency);
  const p = rank.params ?? {};
  if (progress.kind === "target") {
    return `${money(progress.current)} of ${money(progress.target)} ${where(rank)}`;
  }
  if (progress.kind === "remaining") {
    const n = progress.count ?? 0;
    if (n === 0) return "No debts left to cover";
    const which =
      rank.key === "silver" ? `over ${plain(p.maxApr)}%` : "not yet covered";
    return `${n} ${plural(n, "debt", "debts")} ${which} · ${money(progress.amount)} left`;
  }
  return "";
}

/** The panel's second line, or the reason there is no number yet. */
export function requirement(rank: RankView, currency: string): string {
  const reason = rank.lockedReason;
  if (reason) return lockedReasons[reason] ?? "";
  return rank.progress ? status(rank, rank.progress, currency) : "";
}

export const capital = (sentence: string) =>
  sentence.replace(/^./, (c) => c.toUpperCase());

/**
 * The at-risk panel leads with the fix: "$400 more keeps Diamond". Ranks stack, so the rank at
 * risk is often fine itself and a lower one slipped (`causeRank`). The fix is then worded for
 * that rank: "$400 more in your emergency fund keeps Diamond".
 */
export function fix(
  risk: AtRiskView,
  ladder: RankView[],
  currency: string,
): string {
  const rank = ladder.find((r) => r.key === risk.rank);
  const cause = ladder.find((r) => r.key === risk.causeRank) ?? rank;
  const name = rank?.name ?? "";
  const s = risk.shortfall;
  const money = (v: string) => formatMoney(v, currency);
  // Something to do rather than an amount: "Enter the APR on your debt to keep Gold".
  const todo = risk.reason && lockedReasons[risk.reason];
  if (todo) return `${todo} to keep ${name}`;
  if (s?.kind === "target" && s.current && s.target) {
    const more = `${money(minus(s.target, s.current))} more`;
    const measured = where(cause ?? {});
    return cause && cause.key !== rank?.key
      ? `${more} ${measured} keeps ${name}`
      : `${more} keeps ${name}`;
  }
  if (s?.kind === "remaining" && s.amount)
    return `Paying off ${money(s.amount)} keeps ${name}`;
  return cause ? capital(`${goal(cause, currency)} to keep ${name}`) : "";
}

/** The slip counting down on its own: "$25,703.24 more in your emergency fund". */
function fixAlone(
  risk: AtRiskView,
  ladder: RankView[],
  currency: string,
): string {
  const cause = ladder.find((r) => r.key === (risk.causeRank ?? risk.rank));
  const s = risk.shortfall;
  if (s?.kind === "target" && s.current && s.target)
    return `${formatMoney(minus(s.target, s.current), currency)} more ${where(cause ?? {})}`;
  if (s?.kind === "remaining" && s.amount)
    return `Pay off ${formatMoney(s.amount, currency)}`;
  return cause ? capital(goal(cause, currency)) : "";
}

/** What a rank measures: the emergency fund, debts, or everything saved. */
const measureOf = (key: string | undefined): RiskNeed["measure"] =>
  key === "bronze" || key === "gold"
    ? "fund"
    : key === "silver" || key === "platinum"
      ? "debts"
      : "savings";

/**
 * The highest short rank on each measure up to the at-risk one (Legend's shortfall covers
 * Grandmaster's), the measure counting down first. The server's `shortfall` is already the highest
 * on that measure, so nothing else on it is left to name.
 */
function shortMeasures(risk: AtRiskView, ladder: RankView[]) {
  const highest = new Map(
    shortUpTo(ladder, risk.rank).map((rank) => [measureOf(rank.key), rank]),
  );
  const first = measureOf(risk.causeRank ?? risk.rank);
  const rest = [...highest].filter(([measure]) => measure !== first);
  return { first: [first, highest.get(first)] as const, rest };
}

/**
 * What the at-risk rank needs besides the slip that is counting down, one phrase per measure:
 * "$5,000 of debt paid off and $1,900,000 more saved". Empty when the one fix is enough.
 */
function alsoNeeded(
  risk: AtRiskView,
  ladder: RankView[],
  currency: string,
): string {
  const phrases = shortMeasures(risk, ladder).rest.map(
    ([measure, { key, progress }]) => {
      if (measure === "debts")
        return `${formatMoney(progress?.amount ?? "0", currency)} of debt paid off${key === "platinum" ? " or covered" : ""}`;
      const more = minus(progress?.target ?? "0", progress?.current ?? "0");
      return `${formatMoney(more, currency)} more ${where({ key })}`;
    },
  );
  return new Intl.ListFormat("en-US", { type: "conjunction" }).format(phrases);
}

/** One thing an at-risk rank needs, for a list of them. */
export type RiskNeed = {
  measure: "fund" | "debts" | "savings";
  /** "Emergency fund" */
  label: string;
  /** "$25,703.24 to go" */
  amount: string;
  /** "$1,000 of $26,703.24", or how many debts. */
  detail: string;
  /** What a target scaled to spending stands for: "3 months of expenses". */
  basis?: string;
  /** How far along a money target is; none for debts. */
  percent?: number;
};

const needLabels = {
  fund: "Emergency fund",
  debts: "Debt",
  savings: "Total savings",
};

/** What a target scaled to spending stands for: "25 years of expenses"; none for a fixed one. */
function ofExpenses(rank: RankView | undefined): string | undefined {
  const { spendingMonths, spendingMultiple } = rank?.params ?? {};
  const [n, one, many] = spendingMultiple
    ? [Number(spendingMultiple), "year", "years"]
    : [Number(spendingMonths ?? 0), "month", "months"];
  return n ? `${n} ${plural(n, one, many)} of expenses` : undefined;
}

/**
 * Everything short that keeps the rank at risk, each once, the one counting down first. Empty when
 * the fix is something to do rather than an amount; `atRiskFix` words that.
 */
export function riskNeeds(
  risk: AtRiskView,
  ladder: RankView[],
  currency: string,
): RiskNeed[] {
  if (risk.reason) return [];
  const money = (v: string | undefined) => formatMoney(v ?? "0", currency);
  const { first, rest } = shortMeasures(risk, ladder);
  return [first, ...rest].flatMap(([measure, rank], i): RiskNeed[] => {
    const p = i === 0 ? (risk.shortfall ?? rank?.progress) : rank?.progress;
    const label = needLabels[measure];
    if (p?.kind === "target" && p.current && p.target)
      return [
        {
          measure,
          label,
          amount: `${money(minus(p.target, p.current))} to go`,
          detail: `${money(p.current)} of ${money(p.target)}`,
          basis: ofExpenses(rank),
          percent: p.percent,
        },
      ];
    if (p?.kind === "remaining") {
      const n = p.count ?? 0;
      return [
        {
          measure,
          label,
          amount: `${money(p.amount)} to go`,
          detail: `${n} ${plural(n, "debt", "debts")} to pay off${rank?.key === "platinum" ? " or cover" : ""}`,
        },
      ];
    }
    return [];
  });
}

/** The line above that list: "Fix all 3 to keep Legend. Your emergency fund comes first." */
export function riskNeedsLead(needs: RiskNeed[], rank: string): string {
  if (needs.length < 2) return `Fix this to keep ${rank}.`;
  const first = {
    fund: "Your emergency fund comes",
    debts: "Your debt comes",
    savings: "Your savings come",
  }[needs[0].measure];
  const all = needs.length === 2 ? "both" : `all ${needs.length}`;
  return `Fix ${all} to keep ${rank}. ${first} first.`;
}

/** "$25,703.24 to go" for a rank short of a money target; "" otherwise. */
export function toGo(
  rank: RankView,
  currency: string,
  format: (amount: string, currency: string) => string = formatMoney,
): string {
  const p = rank.progress;
  return p?.kind === "target" && p.current && p.target && belowOwnBar(rank)
    ? `${format(minus(p.target, p.current), currency)} to go`
    : "";
}

const DAY_MS = 86_400_000;
const NEAR_DAYS = 90;
const growthRanks = new Set(["diamond", "master", "grandmaster", "legend"]);

/** The calendar date (year, month, day) of an instant in a time zone, as a UTC midnight. */
function calendarDay(instant: Date, timeZone: string): number {
  const parts = new Intl.DateTimeFormat("en-CA", {
    timeZone,
    year: "numeric",
    month: "2-digit",
    day: "2-digit",
  }).formatToParts(instant);
  const n = (type: string) =>
    Number(parts.find((part) => part.type === type)?.value);
  return Date.UTC(n("year"), n("month") - 1, n("day"));
}

/**
 * When a rank is projected to be reached, as a phrase for the middle of a sentence: "around Jan 20"
 * within 90 days, "around June, 2027" beyond that. Null unless the server projected a date. "Today"
 * is the date in the user's time zone, and the server's date is a plain calendar day, so neither
 * moves with the browser's zone.
 */
export function projectionPhrase(
  rank: RankView,
  today: Date,
  timeZone: string,
): string | null {
  if (rank.projection !== "projected" || !rank.projectedOn) return null;
  const [y, m, d] = rank.projectedOn.split("-").map(Number);
  const on = Date.UTC(y, m - 1, d);
  const near = (on - calendarDay(today, timeZone)) / DAY_MS <= NEAR_DAYS;
  if (near) {
    const day = new Intl.DateTimeFormat(undefined, {
      month: "short",
      day: "numeric",
      timeZone: "UTC",
    });
    return `around ${day.format(on)}`;
  }
  // "May, 2027": the month and year from Intl, joined with a comma.
  const parts = new Intl.DateTimeFormat(undefined, {
    month: "long",
    year: "numeric",
    timeZone: "UTC",
  }).formatToParts(on);
  const part = (type: string) => parts.find((p) => p.type === type)?.value;
  return `around ${part("month")}, ${part("year")}`;
}

/** Follows a projected date: "Around May, 2027 on current pace". */
export const onCurrentPace = "on current pace";

/**
 * The projection line for a rank, starting a sentence: "Around April, 2027 on current pace",
 * "Unlocks with Platinum", "Not at your current pace", or null (reached, or too little history to say). Diamond and up add the growth they assume;
 * `growth` is the server's yearly growth estimate.
 */
export function projectionText(
  rank: RankView,
  today: Date,
  timeZone: string,
  ladder: RankView[] = [],
  growth?: string,
): string | null {
  // A rank whose own rule is already met comes with a lower rank: name that rank, not a date.
  const unlocks = unlocksText(rank, ladder);
  if (unlocks) return unlocks;
  if (rank.projection === "no_pace") return "Not at your current pace";
  const phrase = projectionPhrase(rank, today, timeZone);
  if (!phrase) return null;
  const note = growthNote(rank, growth);
  const sentence = `${capital(phrase)} ${onCurrentPace}`;
  return note ? `${sentence} · ${note}` : sentence;
}

/**
 * The growth a Diamond-to-Legend date assumes, "assumes 7% a year investment return, after
 * inflation", or null for the other ranks. The rate is the server's `growth` field.
 */
export function growthNote(rank: RankView, growth?: string): string | null {
  return growthRanks.has(rank.key ?? "") && growth
    ? `assumes ${percentOf(growth)}% a year investment return, after inflation`
    : null;
}

export const days = (n: number) => `${n} ${plural(n, "day", "days")}`;

/**
 * The fix for an at-risk rank, in words, plus a link for each account to reconnect. Each link opens
 * the account's bank connection in Settings, where Reconnect and Disconnect live. The server
 * says why the rank is at risk (`reason`); an amount shortfall has no reason and is worded by
 * `fix`. `hasDays` says the sentence already names the days left; when it is false the caller
 * adds "N days to recover" after it.
 */
export function atRiskFix(
  risk: AtRiskView,
  ladder: RankView[],
  currency = "USD",
): {
  text: string;
  links: { href: string; label: string; ariaLabel?: string }[];
  hasDays: boolean;
} {
  const name = ladder.find((r) => r.key === risk.rank)?.name ?? "";
  const left = days(risk.daysLeft ?? 0);
  switch (risk.reason) {
    case "reconnect_account": {
      const accounts = risk.accounts ?? [];
      const label = (a: (typeof accounts)[number]) =>
        a.institutionName || a.name || "";
      const names = new Intl.ListFormat(undefined, {
        style: "long",
        type: "conjunction",
      }).format([...new Set(accounts.map(label))]);
      return {
        text: `Reconnect ${names} within ${left} to keep ${name}.`,
        // Links that read the same get the account name in their accessible name.
        links: accounts.map((a) => ({
          href: connectionHref(a.connectionId),
          label: `Reconnect ${label(a)}`,
          ...(accounts.filter((o) => label(o) === label(a)).length > 1 && {
            ariaLabel: `Reconnect ${label(a)} (${a.name})`,
          }),
        })),
        hasDays: true,
      };
    }
    case "enter_apr":
      return {
        text: `Enter the APR on your debt within ${left} to keep ${name}.`,
        links: [],
        hasDays: true,
      };
    case "needs_spending_history":
      return {
        text: `${name} needs more history to check. You have ${left} before it drops.`,
        links: [],
        hasDays: true,
      };
    default: {
      // One fix keeps the rank only when nothing else it needs is short.
      const keeps = fix(risk, ladder, currency);
      const also = risk.reason ? "" : alsoNeeded(risk, ladder, currency);
      return also
        ? {
            text: `${fixAlone(risk, ladder, currency)} within ${left}. ${name} also needs ${also}.`,
            links: [],
            hasDays: true,
          }
        : { text: keeps, links: [], hasDays: false };
    }
  }
}

export const states: Record<string, string> = {
  reached: "Reached",
  in_progress: "In progress",
  next: "Next",
  locked: "Locked",
};

export const atRiskHeadline = (rank: string, days: number) =>
  `${rank} at risk · ${days} ${plural(days, "day", "days")} to recover`;

export const daysToRecover = (days: number) =>
  `${days} ${plural(days, "day", "days")} to recover`;

export const paused = (rank: string, clearIn: number, daysLeft: number) =>
  `${rank}: met today. Keep it up ${clearIn} more ${plural(clearIn, "day", "days")} to clear the countdown (${days(daysLeft)} left if it slips).`;

/**
 * "Unlocks with Gold" for a rank whose own number is met but that waits on a lower rank (ranks
 * stack), or null. The server names the highest unmet rank below it.
 */
export function unlocksText(
  rank: RankView,
  ladder: RankView[] = [],
): string | null {
  if (!rank.unlocksWith) return null;
  const lower = ladder.find((r) => r.key === rank.unlocksWith);
  return `Unlocks with ${lower?.name ?? capital(rank.unlocksWith)}`;
}

/**
 * What holding a rank means, to finish "About 1 in 5 couples 35–44 have …": the real ask, never a
 * dollar figure that depends on your own expenses (each household was measured on its own), so the
 * sentence stays true. Bronze's fund is the same amount for everyone, so it names the dollars.
 */
export function achieved(rank: RankView, currency: string): string {
  const p = rank.params ?? {};
  const years = (n: string | undefined) =>
    n === "1" ? "a year" : `${n} years`;
  switch (rank.key) {
    case "iron":
      return "connected their accounts";
    case "bronze":
      return `saved a ${formatMoney(p.emergencyFund ?? "0", currency)} emergency fund`;
    case "silver":
      return `no debt over ${plain(p.maxApr)}% APR besides a mortgage`;
    case "gold":
      return `saved ${p.spendingMonths} months of their expenses`;
    case "platinum":
      return `no debt except a mortgage, or loans under ${plain(p.coverBelowApr)}% APR they could pay off today`;
    case "diamond":
    case "master":
    case "grandmaster":
    case "legend":
      return `saved ${years(p.spendingMultiple)} of their expenses`;
    default:
      return `reached ${rank.name ?? capital(rank.key ?? "")}`;
  }
}

/**
 * What each rank frees you to do, in peace of mind or freedom: one short line per rank. The years a
 * rank asks for are never repeated here, because they are printed right beside it. The themes are
 * Dave Ramsey's (the maintainer, Dec 25, 2026), paraphrased except Legend's, which
 * adapts his "live like no one else" catchphrase. They are never shown as quotes from him.
 */
export function freedom(rank: RankView): string {
  switch (rank.key) {
    case "iron":
      return "You know where your money goes instead of wondering where it went.";
    case "bronze":
      return "When life happens, you won't need a credit card.";
    case "silver":
      return "You stop paying for yesterday and start keeping what you earn.";
    case "gold":
      return "A job loss or a big repair is an inconvenience, not a crisis.";
    case "platinum":
      return "Your paycheck is yours again, not the bank's.";
    case "diamond":
      return "You control your money. It doesn't control you.";
    case "master":
      return "Your money works for you, even while you sleep.";
    case "grandmaster":
      return "You work because you want to, not because you have to.";
    case "legend":
      return "You don't have to work anymore. You lived like no one else, so now you can live and give like no one else.";
    default:
      return "";
  }
}

/**
 * "You've saved $1,412,000, 25 years of your expenses." for a held rank measured in savings
 * against your own expenses (Gold, Diamond to Legend), from the rank's own progress; null for the
 * others, or with no amount yet. It leads the banner, then how many did the same.
 */
export function savedLine(rank: RankView, currency: string): string | null {
  const amount = savedAmount(rank);
  if (!amount || !rank.progress?.current) return null;
  const { value, unit } = amount;
  const what =
    unit === "months"
      ? `${value} ${value === 1 ? "month" : "months"}`
      : value === 1
        ? "a year"
        : `${value} years`;
  return `You've saved ${wholeMoney(rank.progress.current, currency)}, ${what} of your expenses.`;
}

/**
 * A measure's whole number. Division leaves float dust (exactly 28 years came out as
 * 27.999999999999996), so it rounds to 9 places first, like the survey pipeline's MEASURE_PLACES.
 */
const whole = (measure: number) => Math.floor(Number(measure.toFixed(9)));

/**
 * The whole number the saved line shows, with its unit: months of expenses for Gold, whole years
 * for Diamond to Legend, or months for a years rank under one year (a grace period). Null for the
 * other ranks, or with no amount yet.
 */
export function savedAmount(
  rank: RankView,
): { value: number; unit: "months" | "years" } | null {
  const p = rank.params ?? {};
  const progress = rank.progress;
  if (progress?.kind !== "target" || !progress.current || !progress.target)
    return null;
  const share = Number(progress.current) / Number(progress.target);
  if (!(share > 0) || !Number.isFinite(share)) return null;
  if (rank.key === "gold") {
    // Gold's target is its months of expenses, so the months you're at scale with it.
    return {
      value: whole(Number(p.spendingMonths) * share),
      unit: "months",
    };
  }
  if (["diamond", "master", "grandmaster", "legend"].includes(rank.key ?? "")) {
    // Diamond and up: the target is its years of expenses, so the years you're at scale with it.
    const years = Number(p.spendingMultiple) * share;
    return whole(years) >= 1
      ? { value: whole(years), unit: "years" }
      : { value: whole(years * 12), unit: "months" };
  }
  return null;
}

/** The wording the Home and Ranks pages share, so the two never disagree. */
export const rankText = {
  capital,
  states,
  status,
  atRiskHeadline,
  daysToRecover,
  paused,
  goal,
  requirement,
  toGo,
  rankHint,
  noHomeLabel,
  fix,
  atRiskFix,
  riskNeeds,
  riskNeedsLead,
  projectionText,
  unlocksText,
  achieved,
  freedom,
  savedLine,
  savedAmount,
  projectionPhrase,
  growthNote,
};
