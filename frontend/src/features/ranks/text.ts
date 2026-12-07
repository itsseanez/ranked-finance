import { formatMoney } from "@/lib/money";
import { percentOf, plain, rankText } from "@/lib/rank-text";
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
    case "legend":
      return `Financial independence: invested assets of ${p.spendingMultiple}× your yearly spending${p.target ? ` (about ${money(p.target)})` : ""}`;
    default:
      return `${money(p.netWorth)} net worth`;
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
    default:
      return `${name} ${entry.comeback ? "earned back" : "earned"}`;
  }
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
    yourRank: "YOUR RANK",
    unranked: "Unranked",
    topRank: "You have reached the top rank.",
    next: "Next:",
    progress: (rank: string) => `Progress toward ${rank}`,
  },
  ladder: {
    label: "The nine ranks, Legend first",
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
    fix: rankText.fix,
    daysToRecover: rankText.daysToRecover,
  },
  how: {
    heading: "HOW RANKS WORK",
    paragraphs: [
      "Your rank is where you are now. Stay at or above a rank's line long enough and you earn it.",
      "Your rank can move down as well as up. If one is at risk, the banner above the ladder shows what keeps it.",
      "Ranks use only your real balances, never estimates. Your plan's steps are your route up.",
    ],
  },
  history: {
    heading: "YOUR RANK HISTORY",
    empty: "Your rank changes will show here.",
    note: "Drops show here too, so you can see what changed and when.",
    line: historyLine,
  },
  goal: rankText.goal,
  parts: rankText.parts,
  requirement: rankText.requirement,
};
