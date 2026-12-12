import { rankText } from "@/lib/rank-text";
import { nextRank, percentTo, type RanksView } from "@/lib/ranks";

/** What comes after the rank's name: "84% to Gold" or "next: Gold". */
function tailFor(view: RanksView): string {
  const next = nextRank(view);
  const percent = percentTo(view);
  return percent != null
    ? text.ranks.percentTo(percent, next?.name ?? "")
    : text.ranks.nextIs(next?.name ?? "");
}

/** "Silver · 84% to Gold", "Unranked · next: Iron", or just the rank at the top. */
function headlineFor(view: RanksView): string {
  const ladder = view.ladder ?? [];
  const current = ladder.find((r) => r.key === view.rank)?.name;
  if (!nextRank(view)) return current ?? text.ranks.unranked;
  return text.ranks.headline(current ?? text.ranks.unranked, tailFor(view));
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
    stepOne: "Step 1 of your plan",
    you: "You",
    atRisk: "At risk",
    topRank: "You have reached the top rank.",
    track: "The nine ranks, from Iron to Legend",
    states: rankText.states,
    percentTo: (percent: number, next: string) => `${percent}% to ${next}`,
    nextIs: (next: string) => `next: ${next}`,
    headline: (rank: string, tail: string) => `${rank} · ${tail}`,
    atRiskHeadline: rankText.atRiskHeadline,
    reachLabel: (rank: string) => `To reach ${rank}:`,
    afterThat: (rank: string) => `After that: ${rank}`,
    investedLabel: "Invested toward the share of your income",
    progressLabel: (rank: string) => `Progress toward ${rank}`,
    daysToRecover: rankText.daysToRecover,
    headlineFor,
    tailFor,
    youLine,
    goal: rankText.goal,
    parts: rankText.parts,
    requirement: rankText.requirement,
    fix: rankText.atRiskFix,
    projection: rankText.projectionText,
    projectionPhrase: rankText.projectionPhrase,
    growthNote: rankText.growthNote,
    atYourPace: (phrase: string) => `${phrase} on current pace`,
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
    ranges: { "30d": "30D", ytd: "YTD", "1y": "1Y", all: "All" },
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
      "Your car, home, or valuables. They count toward net worth; a rental or second home also counts toward your rank.",
    /** The link at the foot of each card, by group key. */
    /** The add button beside each card's name: a short label, and the full one for screen readers. */
    addShort: "Add",
    add: {
      cash: "Add a cash account",
      investments: "Add an investment",
      liabilities: "Add a liability",
      property: "Add an asset",
    } as Record<string, string>,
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
      "Counts toward your net worth, and toward your rank if it's a rental or second home. You can override the estimate any time. Cars and other assets are entered by hand.",
    cancel: "Cancel",
    addHome: "Add home",
    addOther: "Add asset",
    saving: "Adding…",
  },
};
