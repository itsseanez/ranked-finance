import { formatMoney } from "@/lib/money";
import { days, percentOf, plain, rankText } from "@/lib/rank-text";
import type { RankHistoryEntry, RankView } from "@/lib/ranks";

/** What a rank asks for, as a sentence about the rank itself, from the numbers the server sent. */
function describe(rank: RankView, currency: string): string {
  const p = rank.params ?? {};
  const money = (v: string | undefined) => formatMoney(v ?? "0", currency);
  switch (rank.key) {
    case "iron":
      return "Connect your accounts and track your net worth";
    case "bronze":
      return `${money(p.emergencyFund)} starter emergency fund`;
    case "silver":
      return `No high-interest debt (anything over ${plain(p.maxApr)}% APR)`;
    case "gold":
      return `Emergency fund of ${p.spendingMonths} months of your spending${p.target ? ` (${money(p.target)})` : ""}`;
    case "platinum":
      return `Non-mortgage debt paid off (or low-rate and covered) and ${percentOf(p.investedShare)}% of income invested`;
    case "diamond":
    case "master":
    case "grandmaster":
    case "legend": {
      const n = p.spendingMultiple;
      const years = n === "1" ? "a year" : `${n} years`;
      const lead =
        rank.key === "legend"
          ? "Financial independence: assets you could live off"
          : "Assets you could live off";
      return `${lead}: ${years} of your spending${p.target ? ` (about ${money(p.target)})` : ""}`;
    }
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
    investedLabel: "Invested toward the share of your income",
    describe,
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
  parts: rankText.parts,
  requirement: rankText.requirement,
  hint: rankText.rankHint,
  noHomeLabel: rankText.noHomeLabel,
};
