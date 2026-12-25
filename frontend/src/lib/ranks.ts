import { useState } from "react";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { apiFetch } from "@/lib/api-client";
import type { components } from "@/lib/api-schema";
import {
  accountsQueryKey,
  netWorthQueryKey,
  planQueryKey,
  ranksQueryKey,
} from "@/lib/query-keys";

export type RanksView = components["schemas"]["RanksResponse"];
export type RankView = components["schemas"]["RankView"];
export type ProgressView = components["schemas"]["ProgressView"];
export type RankHistoryEntry = components["schemas"]["RankHistoryEntry"];
export type AtRiskView = components["schemas"]["AtRiskView"];

/** The ladder from the bottom up. The server's ladder comes in this order too. */
export const rankOrder = [
  "iron",
  "bronze",
  "silver",
  "gold",
  "platinum",
  "diamond",
  "master",
  "grandmaster",
  "legend",
] as const;

/** How a rank's badge is drawn: filled in, its colored outline, or a grey outline. */
export type RankLook = "filled" | "outline" | "hidden";

/**
 * A rank keeps its color to itself until it's close: filled in once held (or when it comes with the
 * rank in progress), an outline in its color while it's one of the next two or was held before, and
 * grey otherwise.
 */
export function rankLook(
  rank: RankView | undefined,
  ladder: RankView[],
): RankLook {
  if (!rank) return "hidden";
  if (rank.state === "reached" || comesWithInProgress(rank, ladder))
    return "filled";
  const close = rank.state === "in_progress" || rank.state === "next";
  return close || rank.unlocked ? "outline" : "hidden";
}

/**
 * Whether earning the rank in progress earns this one too: its own number is met, and so is every
 * rank's in between. The ladder is lowest first.
 */
function comesWithInProgress(rank: RankView, ladder: RankView[]): boolean {
  const from = ladder.findIndex((r) => r.state === "in_progress");
  const to = ladder.findIndex((r) => r.key === rank.key);
  return (
    from !== -1 &&
    to > from &&
    ladder.slice(from + 1, to + 1).every((r) => r.unlocksWith)
  );
}

/** The ranks the household has ever held, whose colors can be picked as the app's theme. */
export function unlockedRanks(view: RanksView | undefined) {
  return rankOrder.filter((key) =>
    view?.ladder?.some((rank) => rank.key === key && rank.unlocked),
  );
}

/**
 * Whether today's numbers fall short of a rank's own rule. A held rank can be: at risk, or held on
 * its 30-day average. False when its progress doesn't say. Its rarity then counts who holds the
 * rank, without what they saved or owe, which isn't true of this household.
 */
export function belowOwnBar({ progress }: RankView): boolean {
  if (progress?.kind === "target")
    return Number(progress.current) < Number(progress.target);
  return progress?.kind === "remaining" && (progress.count ?? 0) > 0;
}

/** The ranks up to and including `top` whose own rule today's numbers fall short of, lowest first. */
export function shortUpTo(
  ladder: RankView[],
  top: string | undefined,
): RankView[] {
  const last = rankOrder.findIndex((key) => key === top);
  return rankOrder
    .slice(0, last + 1)
    .map((key) => ladder.find((r) => r.key === key))
    .filter((rank): rank is RankView => rank != null && belowOwnBar(rank));
}

/** Where the lowest slipped rank sits on the ladder, or -1 when nothing is at risk. */
function lowestSlipped(view: RanksView): number {
  const risk = view.atRisk;
  if (!risk) return -1;
  const byKey = new Map((view.ladder ?? []).map((r) => [r.key, r]));
  return rankOrder.findIndex((key) => {
    const rank = byKey.get(key);
    return key === risk.causeRank || (rank != null && belowOwnBar(rank));
  });
}

/**
 * The rank an at-risk household would fall to: ranks stack, so it's the one just below the lowest
 * rank that slipped (Legend with Gold's fund short falls to Silver). Its rarity is the one to show
 * while at risk. Undefined when nothing is at risk.
 */
export function fallsTo(view: RanksView): RankView | undefined {
  const slipped = lowestSlipped(view);
  return slipped > 0
    ? view.ladder?.find((r) => r.key === rankOrder[slipped - 1])
    : undefined;
}

/** The held ranks an at-risk household would lose: the lowest that slipped, up to the held one. */
export function ranksAtRisk(view: RanksView): ReadonlySet<string> {
  const slipped = lowestSlipped(view);
  const held = rankOrder.findIndex((key) => key === view.rank);
  return new Set(slipped < 0 ? [] : rankOrder.slice(slipped, held + 1));
}

/**
 * One color per rank, for its crest. Each is at least 3:1 against the white card (WCAG non-text contrast),
 * so the crest and its white emblem both stay visible. The name is always shown beside it.
 * Silver and Gold are a shade darker than the usual grey and yellow for that reason. Iron and
 * Legend come from theme tokens (styles/theme.css): Iron lightens in dark mode, and Legend is the
 * page's ink, so it flips from black to near-white with its star flipping the other way.
 */
export const rankColors: Record<string, string> = {
  iron: "var(--color-medal-iron)",
  bronze: "#B45309",
  silver: "#7B8494",
  gold: "#B7791F",
  // Platinum's purple is the mockups'; the three above it follow the
  // mockups' teal, pink, and slate blue, darkened to keep 3:1 against a white card.
  platinum: "#5B3FD6",
  diamond: "#0E7490",
  master: "#BE185D",
  grandmaster: "#4F6BB5",
  legend: "var(--color-ink)",
};

/**
 * A rank's accent for rings and lines (the profile avatar's ring, the household badge, Road to
 * Legend's track): its color, with Legend's antique gold (its insignia is cream and gold, not its
 * ink color), and Iron's grey with no rank yet.
 */
export function rankAccent(rank: string | null | undefined): string {
  if (rank === "legend") return "#B8913F";
  return (rank && rankColors[rank]) || "var(--color-medal-iron)";
}

/**
 * Each rank's banner on the Ranks page, one solid color per theme: a pale tint of the rank's color
 * with dark text in light mode, a very deep tone with white text in dark mode. Either way far from
 * the insignia's own tone, so it stands out. Iron, Gold, and Legend are charcoal in
 * dark mode: a dark gold or a dark warm grey is brown, which looks muddy beside the neutral cards.
 */
export const rankBanners: Record<string, { light: string; dark: string }> = {
  iron: { light: "#E7E5E4", dark: "#2A2A2A" },
  bronze: { light: "#FBE3D1", dark: "#431407" },
  silver: { light: "#E2E8F0", dark: "#1E293B" },
  gold: { light: "#FBEFC9", dark: "#2A2A2A" },
  platinum: { light: "#E6E0FD", dark: "#1E1B4B" },
  diamond: { light: "#D2F1F6", dark: "#083344" },
  master: { light: "#FCE1EC", dark: "#500724" },
  grandmaster: { light: "#DDE5F8", dark: "#172554" },
  legend: { light: "#F6EEDC", dark: "#2A2A2A" },
};

export function useRanks() {
  return useQuery({
    queryKey: ranksQueryKey,
    queryFn: () => apiFetch<RanksView>("/api/v1/ranks"),
  });
}

/**
 * What the projection text needs: now, and the user's stored time zone (the same signed-in user the
 * auth feature loads, so this shares its cache entry). Falls back to the browser's zone until it loads.
 */
export function useProjectionClock() {
  const me = useQuery({
    queryKey: ["me"],
    queryFn: () => apiFetch<components["schemas"]["MeResponse"]>("/api/v1/me"),
  });
  // Fixed when the page mounts; a projection doesn't need to tick.
  const [today] = useState(() => new Date());
  return {
    today,
    timeZone:
      me.data?.timeZone ?? Intl.DateTimeFormat().resolvedOptions().timeZone,
  };
}

/** "I don't own my home": Legend then counts every property's equity. */
export function useAnswerNoHome() {
  const client = useQueryClient();
  return useMutation({
    mutationFn: () =>
      apiFetch<void>("/api/v1/accounts/residence", {
        method: "PUT",
        body: JSON.stringify({ ownsNoHome: true }),
      }),
    onSuccess: () =>
      Promise.all([
        client.invalidateQueries({ queryKey: ranksQueryKey }),
        client.invalidateQueries({ queryKey: planQueryKey }),
        client.invalidateQueries({ queryKey: accountsQueryKey }),
        client.invalidateQueries({ queryKey: netWorthQueryKey }),
      ]),
  });
}

/** The first rank not yet reached: the one you are working toward. Undefined at the top. */
export function nextRank(view: RanksView): RankView | undefined {
  return (view.ladder ?? []).find((r) => r.state !== "reached");
}

/**
 * The next rank's percent (0 to 100), or null when its progress isn't a single target
 * (debts left, two parts, or nothing to measure yet).
 */
export function percentTo(view: RanksView): number | null {
  const next = nextRank(view);
  // A reason ("needs income") replaces the number, so a locked rank never reads as "0%".
  if (next?.lockedReason) return null;
  const progress = next?.progress;
  if (progress?.kind !== "target" || progress.percent == null) return null;
  return progress.percent;
}
