import { describe, expect, it } from "vitest";
import { text } from "@/features/ranks/text";
import type { RankView } from "@/lib/ranks";

const ladder = (days: [string, string, number, number][]): RankView[] =>
  days.map(([key, name, earnDays, dropDays]) => ({
    key,
    name,
    earnDays,
    dropDays,
  }));

/** Silver with the days known high-interest debt takes to cost it. */
const withHighInterestDays = (rules: RankView[], days: string): RankView[] =>
  rules.map((r) =>
    r.key === "silver" ? { ...r, params: { highInterestDropDays: days } } : r,
  );

// Every rank earns and drops in 14 days; high-interest debt costs Silver at once.
const shipped = withHighInterestDays(
  ladder([
    ["iron", "Iron", 14, 14],
    ["bronze", "Bronze", 14, 14],
    ["silver", "Silver", 14, 14],
    ["gold", "Gold", 14, 14],
  ]),
  "0",
);

describe("how ranks work", () => {
  it("writesTheShippedNumbersAsThreeSentences", () => {
    expect(text.how.sentences(shipped)).toEqual([
      "Stay at or above a rank's line for 14 days to earn it.",
      "Fall below it for 14 days straight and you drop.",
      "New high-interest debt drops you below Silver right away.",
    ]);
  });

  // "Right away" comes from the high-interest rule the server sends, never from a rank's
  // drop days: a rank that drops in 0 days for any reason is a different rule.
  it("readsRightAwayFromTheHighInterestRule", () => {
    const zeroDropDays = ladder([
      ["iron", "Iron", 14, 14],
      ["silver", "Silver", 14, 0],
    ]);
    expect(text.how.sentences(zeroDropDays).join(" ")).not.toMatch(
      /right away/,
    );
  });

  it("saysTheDaysWhenHighInterestDebtIsNotAtOnce", () => {
    expect(
      text.how.sentences(withHighInterestDays(shipped, "3")).slice(2),
    ).toEqual(["New high-interest debt drops you below Silver after 3 days."]);
  });

  it("usesTheMostCommonDayCounts", () => {
    const rules = ladder([
      ["iron", "Iron", 7, 10],
      ["bronze", "Bronze", 7, 10],
      ["silver", "Silver", 30, 3],
    ]);
    expect(text.how.sentences(rules)).toEqual([
      "Stay at or above a rank's line for 7 days to earn it.",
      "Fall below it for 10 days straight and you drop.",
    ]);
  });

  it("leavesOutRightAwayWhenNoRankDropsAtOnce", () => {
    const rules = ladder([["iron", "Iron", 14, 14]]);
    expect(text.how.sentences(rules).join(" ")).not.toMatch(/right away/);
  });

  it("saysNothingAboutDaysWhenTheServerSendsNone", () => {
    expect(text.how.sentences([{ key: "iron", name: "Iron" }])).toEqual([]);
  });
});

describe("history lines", () => {
  const line = (entry: Parameters<typeof text.history.line>[0]) =>
    text.history.line(entry, [
      { key: "iron", name: "Iron" },
      { key: "bronze", name: "Bronze" },
      { key: "silver", name: "Silver" },
    ]);

  it("writesEachKindInWords", () => {
    expect(line({ kind: "started", rank: "iron" })).toBe("Started at Iron");
    expect(line({ kind: "earned", rank: "silver" })).toBe("Silver earned");
    expect(line({ kind: "earned", rank: "silver", comeback: true })).toBe(
      "Silver earned back",
    );
    expect(line({ kind: "dropped", rank: "bronze" })).toBe("Dropped to Bronze");
    expect(line({ kind: "dropped" })).toBe("Dropped to unranked");
  });

  it("neverPrintsNullForAnUnknownKind", () => {
    expect(line({ kind: "paused" })).not.toMatch(/null|undefined/);
  });
});

describe("tone", () => {
  it("neverBlamesTheUser", () => {
    const all = [
      text.subtitle,
      text.banner.yourRank,
      text.banner.topRank,
      text.ladder.youAreHere,
      ...Object.values(text.ladder.states),
      text.atRisk.headline("Diamond"),
      text.how.heading,
      ...text.how.sentences(shipped),
      text.how.closing,
      text.history.heading,
      text.history.empty,
      text.history.note,
      text.history.line({ kind: "dropped", rank: "bronze" }, shipped),
      text.history.line({ kind: "dropped" }, shipped),
      text.history.line(
        { kind: "earned", rank: "gold", comeback: true },
        shipped,
      ),
    ].join(" ");
    expect(all).not.toMatch(/lost|failed|unrealistic/i);
  });
});
