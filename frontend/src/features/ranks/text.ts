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

const days = (n: number) => `${n} ${n === 1 ? "day" : "days"}`;

/** The general earn and drop sentences, from the most common day counts. */
function generalSentences(ladder: RankView[]): string[] {
  const earn = mostCommon(
    ladder.flatMap((r) => (r.earnDays ? [r.earnDays] : [])),
  );
  const drop = mostCommon(
    ladder.flatMap((r) => (r.dropDays ? [r.dropDays] : [])),
  );
  return [
    earn != null
      ? `Stay at or above a rank's line for ${days(earn)} to earn it.`
      : null,
    drop != null
      ? `Fall below it for ${days(drop)} straight and you drop.`
      : null,
  ].filter((line): line is string => line !== null);
}

/**
 * For each rank that drops at once (0 days), by name: the right-away line, then how long a debt
 * with no APR has, when the rank's data gives those days.
 */
function rightAwaySentences(ladder: RankView[]): string[] {
  return ladder
    .filter((r) => r.dropDays === 0)
    .flatMap((r) => {
      const grace = Number(r.params?.missingAprDropDays ?? 0);
      return [
        `New high-interest debt drops you below ${r.name} right away.`,
        ...(grace > 0
          ? [
              `A debt with no APR entered has ${days(grace)} before it does the same.`,
            ]
          : []),
      ];
    });
}

/** All the day-count sentences, in order: earn, drop, then each right-away line. */
const sentences = (ladder: RankView[]) => [
  ...generalSentences(ladder),
  ...rightAwaySentences(ladder),
];

/** "How ranks work" as paragraphs: the lead with the general rule, right-away lines, the close. */
function paragraphs(ladder: RankView[]): string[] {
  const right = rightAwaySentences(ladder);
  return [
    [text.how.lead, ...generalSentences(ladder)].join(" "),
    right.length > 0 ? right.join(" ") : "",
    text.how.closing,
  ].filter(Boolean);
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
    earning: rankText.earning,
    earningLabel: (rank: string) => `Days toward ${rank}`,
    describe,
  },
  atRisk: {
    headline: (rank: string) => `${rank} at risk`,
    fix: rankText.fix,
    daysToRecover: rankText.daysToRecover,
  },
  how: {
    heading: "How ranks work",
    lead: "Your rank is where you are now.",
    sentences,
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
};
