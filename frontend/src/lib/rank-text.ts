import { connectionHref } from "@/lib/connection-link";
import { formatMoney } from "@/lib/money";
import type { AtRiskView, ProgressView, RankView } from "@/lib/ranks";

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
    "Needs more spending history to work out your monthly spending",
  needs_investing_history:
    "Needs a full month of transactions to measure investing",
  needs_income: "Needs income last month to measure investing",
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
    text: "Which property do you live in? Legend leaves your home out and counts the equity in your other property.",
    linkLabel: "Choose your home",
    offersNoHome: true,
  },
  link_rental_loan: {
    text: "A mortgage isn't linked to a property. Link each mortgage to its property so Legend counts only your equity.",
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
      return `put ${money(p.emergencyFund)} in your emergency fund`;
    case "silver":
      return `pay off debts over ${plain(p.maxApr)}%`;
    case "gold":
      return `build your emergency fund to ${p.spendingMonths} months of spending${p.target ? ` (${money(p.target)})` : ""}`;
    case "platinum":
      return `clear or cover your low-rate debt and invest ${percentOf(p.investedShare)}% of your income`;
    case "legend":
      return `invest ${p.spendingMultiple} times your yearly spending${p.target ? ` (${money(p.target)})` : ""}`;
    default:
      return `reach a net worth of ${money(p.netWorth)}`;
  }
}

/** What a rank's target amount is measured in. */
const where = (rank: RankView) =>
  rank.key === "bronze" || rank.key === "gold"
    ? "in your emergency fund"
    : rank.key === "legend" || rank.key === "platinum"
      ? "invested"
      : "net worth";

/** Where you stand on one measure: "$8,200 of $10,000 in your emergency fund". */
export function status(
  rank: RankView,
  progress: ProgressView,
  currency: string,
): string {
  const money = (v: string | undefined) => formatMoney(v ?? "0", currency);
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

/** Platinum's two requirements, each on its own line; the invested part has its own bar. */
export function parts(rank: RankView, currency: string) {
  const p = rank.progress;
  if (rank.lockedReason || p?.kind !== "parts" || !p.debt || !p.invested)
    return null;
  const debt =
    (p.debt.count ?? 0) === 0 ? "Debt: done" : status(rank, p.debt, currency);
  return {
    debt,
    invested: status(rank, p.invested, currency),
    investedPercent: p.invested.percent ?? 0,
  };
}

/** The panel's second line, or the reason there is no number yet. */
export function requirement(rank: RankView, currency: string): string {
  const reason = rank.lockedReason;
  if (reason) return lockedReasons[reason] ?? "";
  if (rank.progress?.kind === "parts") return "";
  return rank.progress ? status(rank, rank.progress, currency) : "";
}

const capital = (sentence: string) =>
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
      ? `${more} ${measured === "net worth" ? "in net worth" : measured} keeps ${name}`
      : `${more} keeps ${name}`;
  }
  if (s?.kind === "remaining" && s.amount)
    return `Paying off ${money(s.amount)} keeps ${name}`;
  return cause ? capital(`${goal(cause, currency)} to keep ${name}`) : "";
}

export const days = (n: number) => `${n} ${plural(n, "day", "days")}`;

/**
 * The fix for an at-risk rank, in words, plus a link for each account to reconnect. Each link opens
 * the account's bank connection on the Accounts page, where Reconnect and Disconnect live. The server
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
    case "needs_investing_history":
      return {
        text: `${name} needs more history to check. You have ${left} before it drops.`,
        links: [],
        hasDays: true,
      };
    default:
      return { text: fix(risk, ladder, currency), links: [], hasDays: false };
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

/** The wording the Home and Ranks pages share, so the two never disagree. */
export const rankText = {
  states,
  atRiskHeadline,
  daysToRecover,
  goal,
  parts,
  requirement,
  rankHint,
  noHomeLabel,
  fix,
  atRiskFix,
};
