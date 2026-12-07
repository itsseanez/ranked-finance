import { formatMoney } from "@/lib/money";
import {
  nextRank,
  percentTo,
  type AtRiskView,
  type ProgressView,
  type RankView,
  type RanksView,
} from "@/lib/ranks";

/** "8.000" -> "8", "0.15" -> "15" (as a share), so the numbers read like words. */
const plain = (value: string | undefined) => String(Number(value ?? 0));
const percentOf = (share: string | undefined) =>
  String(Math.round(Number(share ?? 0) * 100));
const plural = (n: number, one: string, many: string) => (n === 1 ? one : many);

/** Whole-cent subtraction, so a money difference never goes through float rounding. */
function minus(target: string, current: string) {
  const cents =
    Math.round(Number(target) * 100) - Math.round(Number(current) * 100);
  return (Math.max(0, cents) / 100).toFixed(2);
}

const lockedReasons = (params: Record<string, string>) =>
  ({
    choose_emergency_fund: "Choose your emergency fund account",
    enter_apr: "Enter this card's APR",
    needs_spending_history:
      "Needs more spending history to work out your monthly spending",
    needs_income: `Needs income from the last ${params.windowDays ?? ""} days to measure investing`,
  }) as Record<string, string>;

/** What a rank asks for, in words, from the numbers the server sent. */
function goal(rank: RankView, currency: string): string {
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

/** Where you stand on one measure: "$8,200 of $10,000 in your emergency fund". */
function status(
  rank: RankView,
  progress: ProgressView,
  currency: string,
): string {
  const money = (v: string | undefined) => formatMoney(v ?? "0", currency);
  const p = rank.params ?? {};
  if (progress.kind === "target") {
    const where =
      rank.key === "bronze" || rank.key === "gold"
        ? "in your emergency fund"
        : rank.key === "legend" || rank.key === "platinum"
          ? "invested"
          : "net worth";
    return `${money(progress.current)} of ${money(progress.target)} ${where}`;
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
function parts(rank: RankView, currency: string) {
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
function requirement(rank: RankView, currency: string): string {
  const reason = rank.lockedReason;
  if (reason) return lockedReasons(rank.params ?? {})[reason] ?? "";
  if (rank.progress?.kind === "parts") return "";
  return rank.progress ? status(rank, rank.progress, currency) : "";
}

/** The at-risk panel leads with the fix: "$400 more keeps Diamond". */
function fix(risk: AtRiskView, rank: RankView, currency: string): string {
  const name = rank.name ?? "";
  const s = risk.shortfall;
  const money = (v: string) => formatMoney(v, currency);
  if (s?.kind === "target" && s.current && s.target)
    return `${money(minus(s.target, s.current))} more keeps ${name}`;
  if (s?.kind === "remaining" && s.amount)
    return `Paying off ${money(s.amount)} keeps ${name}`;
  return `${goal(rank, currency)} to keep ${name}`.replace(/^./, (c) =>
    c.toUpperCase(),
  );
}

/** "Silver · 84% to Gold", "Unranked · next: Iron", or just the rank at the top. */
function headlineFor(view: RanksView): string {
  const ladder = view.ladder ?? [];
  const current = ladder.find((r) => r.key === view.rank)?.name;
  const next = nextRank(view);
  if (!next) return current ?? text.ranks.unranked;
  const percent = percentTo(view);
  return text.ranks.headline(
    current ?? text.ranks.unranked,
    percent != null
      ? text.ranks.percentTo(percent, next.name ?? "")
      : text.ranks.nextIs(next.name ?? ""),
  );
}

/** The one line under the track on a phone: "You: Silver · Next: Gold · At risk". */
function youLine(view: RanksView): string {
  const ladder = view.ladder ?? [];
  const current = ladder.find((r) => r.key === view.rank)?.name;
  const next = nextRank(view)?.name;
  return [
    `You: ${current ?? text.ranks.unranked}`,
    next && `Next: ${next}`,
    view.atRisk && text.ranks.atRisk,
  ]
    .filter(Boolean)
    .join(" · ");
}

/** Every piece of UI text for the Home page. */
export const text = {
  ranks: {
    unranked: "Unranked",
    loadFailed: "Your rank couldn't be loaded.",
    loading: "Loading…",
    eyebrow: "ROAD TO LEGEND",
    allRanks: "All ranks",
    you: "You",
    atRisk: "At risk",
    topRank: "You have reached the top rank.",
    track: "The nine ranks, from Iron to Legend",
    rankLink: "See your rank and the road to Legend",
    states: {
      reached: "Reached",
      in_progress: "In progress",
      next: "Next",
      locked: "Locked",
    } as Record<string, string>,
    percentTo: (percent: number, next: string) => `${percent}% to ${next}`,
    nextIs: (next: string) => `next: ${next}`,
    headline: (rank: string, tail: string) => `${rank} · ${tail}`,
    atRiskHeadline: (rank: string, days: number) =>
      `${rank} at risk · ${days} ${plural(days, "day", "days")} to recover`,
    reachLabel: (rank: string) => `To reach ${rank}:`,
    afterThat: (rank: string) => `After that: ${rank}`,
    investedLabel: "Invested toward the share of your income",
    progressLabel: (rank: string) => `Progress toward ${rank}`,
    daysToRecover: (days: number) =>
      `${days} ${plural(days, "day", "days")} to recover`,
    headlineFor,
    youLine,
    goal,
    parts,
    requirement,
    fix,
  },
  page: { title: "Home" },
  netWorth: {
    label: "Net worth",
    loading: "Loading…",
    thisWeek: "this week",
  },
  chart: {
    label: "Net worth over time",
    rangeGroup: "Time range",
    ranges: { "30d": "30D", "1y": "1Y", all: "All" },
    scrubHint:
      "Use the left and right arrow keys to move through the chart, Home and End to jump to the ends.",
    derivedNote: "worked out from transactions",
    showTable: "Show as table",
    hideTable: "Hide table",
    tableCaption: "Net worth by day",
    dateColumn: "Date",
    valueColumn: "Net worth",
    loadingHistory: "Loading…",
    historyFailed: "The chart couldn't be loaded.",
    empty: "No history yet.",
  },
  groups: {
    cash: "Cash",
    investments: "Investments",
    liabilities: "Liabilities",
    property: "Property & other",
  } as Record<string, string>,
  card: {
    count: (n: number, group: string) =>
      group === "property"
        ? `${n} ${n === 1 ? "asset" : "assets"}`
        : `${n} ${n === 1 ? "account" : "accounts"}`,
    noAccounts: "No accounts yet",
    updated: (when: string) => `Updated ${when}`,
    enteredByHand: (when: string) => `Entered by hand · ${when}`,
    needsReconnect: "Needs reconnect",
    notInNetWorth: {
      currency: "Not in net worth until currency support",
      duplicate:
        "Not in net worth until you answer whether it's the same as another account",
    },
    equity: (amount: string) => `Equity ${amount}`,
    emptyProperty:
      "Your car, home, or valuables. They count toward net worth and ranks.",
    addAsset: "+ Add an asset",
    addAnother: "+ Add an asset",
    loadFailed: "Your accounts couldn't be loaded.",
  },
  asset: {
    title: "Add an asset",
    tabs: "Kind of asset",
    home: "Home",
    other: "Car or other",
    address: "Address",
    addressRequired: "Enter the home's address.",
    estimatedValue: "Estimated value",
    estimating: "Looking up an estimate…",
    range: (low: string, high: string) => `Range ${low} to ${high}`,
    estimateSource: "from nearby sales · updated monthly",
    estimateNotFound:
      "We couldn't find an estimate for that address. Enter the value yourself.",
    estimateUnavailable:
      "The estimate service can't be reached right now. Enter the value yourself.",
    mortgage: "Mortgage on this home",
    linkLoan: "Link a loan",
    noLoan: "No loan",
    name: "Name",
    nameHint: "For example, 2019 Honda Civic.",
    nameRequired: "Enter a name.",
    value: "Value",
    valueRequired: "Enter a value, like 18000.",
    footer:
      "Counts toward your net worth and ranks. You can override the estimate any time. Cars and other assets are entered by hand, and they count too.",
    cancel: "Cancel",
    addHome: "Add home",
    addOther: "Add asset",
    saving: "Adding…",
  },
};
