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

/**
 * One medal color per rank. Each is at least 3:1 against the white card (WCAG non-text contrast),
 * so the ring and the white star both stay visible. The name is always shown beside the medal.
 * Silver and Gold are a shade darker than the usual grey and yellow for that reason. Iron and
 * Legend come from theme tokens (styles/theme.css): Iron lightens in dark mode, and Legend is the
 * page's ink, so it flips from black to near-white with its star flipping the other way.
 */
export const rankColors: Record<string, string> = {
  iron: "var(--color-medal-iron)",
  bronze: "#B45309",
  silver: "#7B8494",
  gold: "#B7791F",
  // Platinum is the app's own accent purple, as in the mockups; the three above it follow the
  // mockups' teal, pink, and slate blue, darkened to keep 3:1 against a white card.
  platinum: "#5B3FD6",
  diamond: "#0E7490",
  master: "#BE185D",
  grandmaster: "#4F6BB5",
  legend: "var(--color-ink)",
};

/**
 * The Ranks page banner: one deep near-black for every rank, so each rank's insignia stands out,
 * with a soft glow of the rank's own color behind the insignia. White text on it passes AA. The
 * same in light and dark mode, since the banner carries its own background.
 */
export const RANK_BANNER = "#16161D";
/** The glow behind each rank's insignia: its color, brightened where the rank's own is dark. */
export const rankGlows: Record<string, string> = {
  iron: "#A8A29E",
  bronze: "#D9622B",
  silver: "#A3B1C6",
  gold: "#E0A93B",
  platinum: "#7C5CFF",
  diamond: "#22B8CF",
  master: "#E8457F",
  grandmaster: "#6787E0",
  legend: "#D4AF6A",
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
