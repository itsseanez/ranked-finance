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
    progressLabel: (rank: string) => `Progress toward ${rank}`,
    daysToRecover: rankText.daysToRecover,
    headlineFor,
    tailFor,
    youLine,
    goal: rankText.goal,
    requirement: rankText.requirement,
    fix: rankText.atRiskFix,
    projection: rankText.projectionText,
    projectionPhrase: rankText.projectionPhrase,
    growthNote: rankText.growthNote,
    atYourPace: (phrase: string) => `${phrase} on current pace`,
  },
  page: { title: "Home" },
  compare: {
    heading: "How you compare",
    /** "Compared with couples 35–44" / "Compared with all U.S. households". */
    group: (group: string) => `Compared with ${group}`,
    netWorth: "Net worth",
    spending: "Compared spending",
    debt: "Total debt",
    /** "Higher than about 68% of couples 35–44". */
    percentile: (kind: "higher" | "lower", percent: number, group: string) =>
      `${kind === "higher" ? "Higher" : "Lower"} than about ${percent}% of ${group}`,
    /** "$3,410/mo · average $3,900/mo" (CE figures are averages). */
    spendingLine: (mine: string, average: string) =>
      `${mine}/mo · average ${average}/mo`,
    link: "See how you compare",
    /** Where the link leads: the Reports page's scorecard section. */
    href: "/reports#report-section-compare",
    loadFailed: "The comparison with other households couldn't be loaded.",
  },
};
