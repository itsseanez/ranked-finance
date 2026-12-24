import { sameGroup, type GroupView, type PeersView } from "@/lib/peers";

/** The groups the page used, one per card; null where the card has no group. */
export type UsedGroups = {
  rankShares: GroupView | null;
  netWorth: GroupView | null;
  income: GroupView | null;
};

export const usedGroups = (peers: PeersView): UsedGroups => ({
  rankShares: peers.rankShares?.group ?? null,
  netWorth: peers.netWorth?.group ?? null,
  income: peers.income?.group ?? null,
});

/**
 * Where the last groups shown are remembered: per household and person, so switching households
 * or sharing a browser doesn't read as a group change. Null until the household is known.
 */
export const groupStorageKey = (
  householdId: string | undefined,
  userId: string | undefined,
): string | null =>
  householdId ? `peer-group-last:${householdId}:${userId ?? ""}` : null;

/** The stored groups, or null when there are none or they can't be read. */
function parse(stored: string | null): Partial<UsedGroups> | null {
  if (stored == null) return null;
  try {
    const parsed: unknown = JSON.parse(stored);
    return parsed != null && typeof parsed === "object"
      ? (parsed as Partial<UsedGroups>)
      : null;
  } catch {
    return null;
  }
}

const cards = (groups: UsedGroups) =>
  Object.keys(groups) as (keyof UsedGroups)[];

/**
 * Whether the comparison group changed since the stored visit. Only cards with a group on both
 * visits count: a card appearing or disappearing (income history arriving, say) isn't a change. No
 * stored value, or one that can't be read, is a first visit.
 */
export function groupChanged(
  last: string | null,
  current: UsedGroups,
): boolean {
  const before = parse(last);
  if (!before) return false;
  return cards(current).some((card) => {
    const was = before[card];
    const now = current[card];
    return was != null && now != null && !sameGroup(was, now);
  });
}

/** What to store after this visit: the current groups, keeping a hidden card's last one. */
export function rememberGroups(
  last: string | null,
  current: UsedGroups,
): string {
  const before = parse(last);
  const merged = { ...current };
  for (const card of cards(current)) {
    merged[card] = current[card] ?? before?.[card] ?? null;
  }
  return JSON.stringify(merged);
}
