import { formatMoney, wholeMoney } from "@/lib/money";
import { peersText } from "@/lib/peers-text";
import {
  capital,
  days,
  percentOf,
  plain,
  plural,
  projectionPhrase,
  rankText,
} from "@/lib/rank-text";
import type { RankHistoryEntry, RankView } from "@/lib/ranks";

/** What a rank asks for, as a sentence about the rank itself, from the numbers the server sent. */
function describe(
  rank: RankView,
  currency: string,
  tracked = rank.state === "in_progress",
): string {
  const p = rank.params ?? {};
  const money = (v: string | undefined) => formatMoney(v ?? "0", currency);
  // Short and parallel: what the rank is. A tracked rank shows its live "$x of $y" under its
  // bar, so only the other rows add their dollar target here.
  const years = (n: string | undefined) =>
    n === "1" ? "A year" : `${n} years`;
  const amount =
    !tracked && p.target ? ` (${wholeMoney(p.target, currency)})` : "";
  switch (rank.key) {
    case "iron":
      return "Accounts connected";
    case "bronze":
      return `${money(p.emergencyFund)} emergency fund`;
    case "silver":
      // A mortgage is left out (Dec 25, 2026), so a high-rate mortgage never blocks the climb.
      return `No debt over ${plain(p.maxApr)}% APR besides a mortgage`;
    case "gold":
      return `${p.spendingMonths} months of expenses in your emergency fund${amount}`;
    case "platinum":
      // Low-rate loans you could pay off today (cash beyond Gold's emergency fund) count too.
      return `No debt except a mortgage, or loans under ${plain(p.coverBelowApr)}% APR you could pay off today`;
    case "diamond":
    case "master":
    case "grandmaster":
      return `${years(p.spendingMultiple)} of expenses saved${amount}`;
    case "legend":
      return `Financial independence: ${years(p.spendingMultiple).toLowerCase()} of expenses saved${amount}`;
    default:
      return rank.name ?? "";
  }
}

/** The rank's name for a history entry, or null for a drop below Iron. */
const nameOf = (key: string | undefined, ladder: RankView[]) =>
  key ? (ladder.find((r) => r.key === key)?.name ?? key) : null;

/**
 * The ranks earned at the same moment as this one, on the way up from `before` (the rank held
 * just before; null from unranked, undefined when unknown): ", with Gold through Grandmaster",
 * ", with Gold and Platinum", ", with Silver", or nothing. Ranks stack, so a jump earns them all.
 */
function alongTheWay(
  entry: RankHistoryEntry,
  ladder: RankView[],
  before: string | null | undefined,
): string {
  if (
    entry.kind !== "started" &&
    (entry.kind !== "earned" || before === undefined)
  )
    return "";
  const to = ladder.findIndex((r) => r.key === entry.rank);
  const from =
    entry.kind === "started" || before == null
      ? -1
      : ladder.findIndex((r) => r.key === before);
  const between = ladder.slice(from + 1, to).map((r) => r.name ?? r.key ?? "");
  if (to < 0 || between.length === 0) return "";
  if (between.length === 1) return `, with ${between[0]}`;
  if (between.length === 2) return `, with ${between[0]} and ${between[1]}`;
  return `, with ${between[0]} through ${between.at(-1)}`;
}

/**
 * "Silver earned", "Silver earned back", "Dropped to Bronze", "Started at Iron", and on a jump the
 * ranks earned with it: "Legend earned, with Diamond through Grandmaster".
 */
function historyLine(
  entry: RankHistoryEntry,
  ladder: RankView[],
  before?: string | null,
): string {
  const name = nameOf(entry.rank, ladder);
  const along = alongTheWay(entry, ladder, before);
  switch (entry.kind) {
    case "dropped":
      return name ? `Dropped to ${name}` : "Dropped to unranked";
    case "started":
      return `Started at ${name ?? "Iron"}${along}`;
    case "earned":
      return `${name} ${entry.comeback ? "earned back" : "earned"}${along}`;
    default:
      // A kind this page doesn't know yet: show the rank, never "null earned".
      return name ?? "";
  }
}

/** The most common value, the smaller one on a tie; undefined when there are none. */
function mostCommon(values: number[]): number | undefined {
  const counts = new Map<number, number>();
  for (const v of values) counts.set(v, (counts.get(v) ?? 0) + 1);
  return [...counts.entries()].sort(
    (a, b) => b[1] - a[1] || a[0] - b[0],
  )[0]?.[0];
}

/** The general rule sentences, then one for each rank whose grace differs from the usual. */
export function graceSentences(ladder: RankView[]): string[] {
  const usual = mostCommon(
    ladder.flatMap((r) => (r.graceDays ? [r.graceDays] : [])),
  );
  const different = ladder.filter(
    (r) => r.graceDays && usual != null && r.graceDays !== usual,
  );
  return [
    text.how.reach,
    ...(usual != null ? [text.how.slip(days(usual))] : []),
    ...different.map((r) => `${r.name} allows ${days(r.graceDays ?? 0)}.`),
    text.how.reconnect,
  ];
}

/** "How ranks work" as paragraphs: the rules, the bank note, the close. */
function paragraphs(ladder: RankView[]): string[] {
  const lines = graceSentences(ladder);
  return [
    [text.how.lead, ...lines.slice(0, -1)].join(" "),
    lines[lines.length - 1],
    text.how.closing,
  ];
}

const ordinalRules = new Intl.PluralRules("en-US", { type: "ordinal" });
const ordinalSuffixes: Record<string, string> = {
  one: "st",
  two: "nd",
  few: "rd",
  other: "th",
};
/** 1 -> "1st", 42 -> "42nd", 13 -> "13th". */
const ordinal = (n: number) =>
  `${n}${ordinalSuffixes[ordinalRules.select(n)] ?? "th"}`;

/** Every piece of UI text for the Ranks page. */
export const text = {
  title: "Ranks",
  subtitle: "Road to Legend: climb by reaching standard money milestones.",
  loading: "Loading…",
  loadFailed: "Your ranks couldn't be loaded.",
  banner: {
    yourRank: "Your rank",
    howRare: "How rare you are",
    unranked: "Unranked",
    next: (rank: string) => `Next: ${rank}`,
    nextGoal: (rank: string, goal: string) => `Next: ${rank}, ${goal}`,
    percentTo: (percent: number, rank: string) => `${percent}% to ${rank}`,
    progress: (rank: string) => `Progress toward ${rank}`,
  },
  group: {
    edit: "Edit about you",
    /** After the group's chips: "Based on Alex". */
    basedOn: (name: string) => `Based on ${name}`,
    usOnly: peersText.usOnly,
    loadFailed: "The comparison with other households couldn't be loaded.",
  },
  notices: {
    updated: (survey: string) =>
      `Comparison data updated to ${survey}. Your numbers may shift for that reason alone.`,
    dismiss: "Dismiss",
    dismissLabel: "Dismiss the data update notice",
    groupChanged: (group: string) => `Your comparison group is now ${group}.`,
  },
  next: {
    heading: "Where your plan takes you",
    /** "Reaching Platinum puts you among the 12% of couples 35–44 who have." */
    line: (rank: string, percent: number, group: string) =>
      percent < 1
        ? `Reaching ${rank} puts you among fewer than 1% of ${group}.`
        : `Reaching ${rank} puts you among the ${percent}% of ${group} who have.`,
  },
  cards: {
    netWorth: "Net worth",
    income: "Income after tax",
    /** English ordinals: "41st percentile". */
    percentile: (p: number) =>
      p < 1 ? "Below the 1st percentile" : `${ordinal(p)} percentile`,
    standing: (
      what: string,
      kind: "higher" | "lower",
      percent: number,
      group: string,
    ) => `Your ${what} is ${kind} than about ${percent}% of ${group}.`,
    standingWhat: { netWorth: "net worth", income: "income after tax" },
    incomeNote:
      "Deposits into shared accounts, after tax and payroll deductions like 401(k).",
    months: (n: number) => `Based on ${n} months.`,
    /** Under the standing sentence (which names the group): "Median $1,064.75 · 2025 SIPP". */
    detail: (money: string, survey: string) => `Median ${money} · ${survey}`,
    tableCaption: (what: string) => `${what} compared with other households`,
    columns: {
      percentile: "Percentile",
      median: "Median",
      survey: "Survey",
      group: "Group",
    },
  },
  sources: {
    heading: "Where these numbers come from",
    /** The list's name for screen readers: which survey feeds which number. */
    fromLabel: "Survey behind each number",
    fromWhat: {
      rankShares: "Rank shares",
      netWorth: "Net worth",
      income: "Income after tax",
    },
    adjusted: (month: string) =>
      `Dollar amounts adjusted for inflation to ${month}.`,
    survey: (year: number, name: string) => `the ${year} ${name}`,
    group: (group: string) => `Compared with ${group}.`,
    fellBack: (what: string, group: string) =>
      `${what} compare with ${group}, the closest group the survey has.`,
    fellBackWhat: {
      rankShares: "Rank shares",
      netWorth: "Net worth figures",
      income: "Income figures",
    },
    joint: "Share joint accounts with the household for a fair comparison.",
  },
  paused: (rank: string, clearIn: number, daysLeft: number) =>
    `${rank}: met today. Keep it up ${clearIn} more ${plural(clearIn, "day", "days")} to clear the countdown (${days(daysLeft)} left if it slips).`,
  ladder: {
    heading: "The nine ranks, Legend first",
    /** Under the ladder: where its shares come from. */
    sharesFrom: (survey: string) => `Shares of households from the ${survey}.`,
    /** The labels over a row's facts. */
    shareLabel: "Reached by",
    dateLabel: "Estimated date",
    freesLabel: "What it gives you",
    /** "83% of couples 35–44", under "Reached by"; a tiny share reads "Fewer than 1%". */
    share: (percent: number, group: string) =>
      `${percent < 1 ? "Fewer than 1%" : `${percent}%`} of ${group}`,
    /** "Around June, 2043", or "Not at your current pace"; null when the server can't say. */
    date: (rank: RankView, today: Date, timeZone: string) =>
      rank.projection === "no_pace"
        ? "Not at your current pace"
        : capital(projectionPhrase(rank, today, timeZone) ?? "") || null,
    /** Under the ladder, for the ranks whose dates count on investments growing. */
    growth: (rate: string) =>
      `Dates for Diamond to Legend assume a ${percentOf(rate)}% a year investment return, after inflation.`,
    /** Where you stand on a rank's own rule, to the dollar, or why there's no number yet. */
    standing: (rank: RankView, currency: string) => {
      const p = rank.progress;
      return !rank.lockedReason && p?.kind === "target"
        ? rankText.status(rank, p, currency, wholeMoney)
        : rankText.requirement(rank, currency);
    },
    toGo: (rank: RankView, currency: string) =>
      rank.lockedReason ? "" : rankText.toGo(rank, currency, wholeMoney),
    youAreHere: "You are here",
    states: rankText.states,
    /** A held rank you would lose if the one that slipped isn't fixed in time. */
    atRisk: "At risk",
    inProgress: rankText.states.in_progress,
    percent: (n: number) => `${n}%`,
    progressLabel: (rank: string) => `Progress toward ${rank}`,
    describe,
    unlocks: rankText.unlocksText,
  },
  atRisk: {
    headline: (rank: string) => `${rank} at risk`,
    fix: rankText.atRiskFix,
    daysToRecover: rankText.daysToRecover,
  },
  how: {
    heading: "How ranks work",
    lead: "Your rank is where you are now.",
    reach: "You reach a rank the day you meet it and every rank below it.",
    slip: (days: string) =>
      `If you slip below one, you have ${days} to get back.`,
    reconnect:
      "If a bank needs reconnecting, its numbers can't be checked. Reconnect it or enter it by hand within the same days.",
    graceSentences,
    paragraphs,
    closing:
      "Ranks use only your real balances, never estimates. If a rank is at risk, the banner above the ladder shows what keeps it. Your plan's steps are your route up.",
  },
  history: {
    heading: "Your rank history",
    empty: "Your rank changes will show here.",
    note: "Drops show here too, so you can see what changed and when.",
    line: historyLine,
  },
  goal: rankText.goal,
  requirement: rankText.requirement,
  hint: rankText.rankHint,
  noHomeLabel: rankText.noHomeLabel,
};
