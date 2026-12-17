import { formatMoney } from "@/lib/money";
import { days, percentOf, plain, rankText } from "@/lib/rank-text";
import type { RankHistoryEntry, RankView } from "@/lib/ranks";

/** What a rank asks for, as a sentence about the rank itself, from the numbers the server sent. */
function describe(rank: RankView, currency: string): string {
  const p = rank.params ?? {};
  const money = (v: string | undefined) => formatMoney(v ?? "0", currency);
  // Short and parallel: what the rank is. The rank in progress shows its live "$x of $y" line, so
  // only the other rows add their dollar target here.
  const years = (n: string | undefined) =>
    n === "1" ? "A year" : `${n} years`;
  const amount =
    rank.state !== "in_progress" && p.target ? ` (${money(p.target)})` : "";
  switch (rank.key) {
    case "iron":
      return "Accounts connected";
    case "bronze":
      return `${money(p.emergencyFund)} emergency fund`;
    case "silver":
      return `No debt over ${plain(p.maxApr)}% APR`;
    case "gold":
      return `${p.spendingMonths} months of expenses in your emergency fund${amount}`;
    case "platinum":
      return "Only a mortgage left";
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

/** "Silver earned", "Silver earned back", "Dropped to Bronze", "Started at Iron". */
function historyLine(entry: RankHistoryEntry, ladder: RankView[]): string {
  const name = nameOf(entry.rank, ladder);
  switch (entry.kind) {
    case "dropped":
      return name ? `Dropped to ${name}` : "Dropped to unranked";
    case "started":
      return `Started at ${name ?? "Iron"}`;
    case "earned":
      return `${name} ${entry.comeback ? "earned back" : "earned"}`;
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

/** Every piece of UI text for the Ranks page. */
const estimateNames: Record<string, string> = {
  conservative: "Conservative",
  standard: "Standard",
  generous: "Generous",
};

export const text = {
  title: "Ranks",
  subtitle: "Road to Legend: climb by reaching standard money milestones.",
  tabs: {
    label: "Ranks views",
    ladder: "Ladder",
    compare: "How you compare",
    comingLater: "Coming later",
  },
  loading: "Loading…",
  loadFailed: "Your ranks couldn't be loaded.",
  banner: {
    yourRank: "Your rank",
    unranked: "Unranked",
    topRank: "You have reached the top rank.",
    next: "Next:",
    progress: (rank: string) => `Progress toward ${rank}`,
  },
  ladder: {
    heading: "The nine ranks, Legend first",
    youAreHere: "You are here",
    states: rankText.states,
    inProgress: rankText.states.in_progress,
    percent: (n: number) => `${n}%`,
    progressLabel: (rank: string) => `Progress toward ${rank}`,
    describe,
    projection: rankText.projectionText,
  },
  estimates: {
    legend: "Estimated dates",
    description: "Worst case to best. Your rank never uses an estimate.",
    /** "Standard · 7%", with the rate from the server. */
    option: (view: string, rate: string | undefined) => {
      const name = estimateNames[view] ?? view;
      return rate ? `${name} · ${percentOf(rate)}%` : name;
    },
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
