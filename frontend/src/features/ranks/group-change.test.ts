import { describe, expect, it } from "vitest";
import {
  groupChanged,
  groupStorageKey,
  rememberGroups,
  usedGroups,
} from "@/features/ranks/group-change";
import type { GroupView, PeersView } from "@/lib/peers";

const couples: GroupView = {
  ageBand: "35_44",
  householdType: "couple",
  unit: "household",
  fellBack: false,
};
const singles: GroupView = { ...couples, householdType: "single" };

const peers = (groups: {
  rankShares?: GroupView;
  netWorth?: GroupView;
  income?: GroupView;
}): PeersView =>
  ({
    usOnly: false,
    rankShares: groups.rankShares ? { group: groups.rankShares } : undefined,
    netWorth: groups.netWorth ? { group: groups.netWorth } : undefined,
    income: groups.income ? { group: groups.income } : undefined,
  }) as PeersView;

const stored = (p: PeersView) => JSON.stringify(usedGroups(p));

describe("groupChanged", () => {
  it("is false on the first visit, which only remembers the groups", () => {
    expect(groupChanged(null, usedGroups(peers({ rankShares: couples })))).toBe(
      false,
    );
  });

  it("is false when the same groups are used again", () => {
    const p = peers({ rankShares: couples, netWorth: couples });
    expect(groupChanged(stored(p), usedGroups(p))).toBe(false);
  });

  it("is true when a group used on both visits differs", () => {
    const before = peers({ rankShares: couples, netWorth: couples });
    const after = peers({ rankShares: singles, netWorth: singles });
    expect(groupChanged(stored(before), usedGroups(after))).toBe(true);
  });

  it("ignores a card appearing or disappearing", () => {
    const before = peers({ rankShares: couples });
    const after = peers({ rankShares: couples, income: singles });
    expect(groupChanged(stored(before), usedGroups(after))).toBe(false);
    expect(groupChanged(stored(after), usedGroups(before))).toBe(false);
  });

  it("treats an unreadable stored value as a first visit", () => {
    expect(
      groupChanged("not json", usedGroups(peers({ rankShares: couples }))),
    ).toBe(false);
  });
});

describe("rememberGroups", () => {
  it("keeps a hidden card's last group, so its return is still compared", () => {
    const both = peers({ rankShares: couples, income: couples });
    const noIncome = peers({ rankShares: couples });
    const kept = rememberGroups(stored(both), usedGroups(noIncome));
    const back = peers({ rankShares: couples, income: singles });
    expect(groupChanged(kept, usedGroups(back))).toBe(true);
  });

  it("stores the current groups on the first visit", () => {
    const p = peers({ rankShares: couples });
    expect(rememberGroups(null, usedGroups(p))).toBe(stored(p));
  });
});

describe("groupStorageKey", () => {
  it("is per household and person", () => {
    expect(groupStorageKey("h1", "u1")).toBe("peer-group-last:h1:u1");
    expect(groupStorageKey("h1", "u1")).not.toBe(groupStorageKey("h2", "u1"));
  });

  it("is null until the household is known", () => {
    expect(groupStorageKey(undefined, "u1")).toBeNull();
  });
});
