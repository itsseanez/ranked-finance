import { describe, expect, it } from "vitest";
import { text } from "@/features/ranks/text";
import type { RankView } from "@/lib/ranks";

const ladder = (rows: [string, string, number][]): RankView[] =>
  rows.map(([key, name, graceDays]) => ({ key, name, graceDays }));

// Every rank gives 14 days to get back, except Legend with 30.
const shipped = ladder([
  ["iron", "Iron", 14],
  ["bronze", "Bronze", 14],
  ["silver", "Silver", 14],
  ["gold", "Gold", 14],
  ["legend", "Legend", 30],
]);

describe("how ranks work", () => {
  it("graceSentencesNameLegendsThirtyDays", () => {
    expect(text.how.graceSentences(shipped)).toEqual([
      "You reach a rank the day you meet it and every rank below it.",
      "If you slip below one, you have 14 days to get back.",
      "Legend allows 30 days.",
      "If a bank needs reconnecting, its numbers can't be checked. Reconnect it or enter it by hand within the same days.",
    ]);
  });

  it("noRightAwaySentence", () => {
    expect(text.how.graceSentences(shipped).join(" ")).not.toMatch(
      /right away/,
    );
  });

  it("usesTheMostCommonGrace", () => {
    const rules = ladder([
      ["iron", "Iron", 7],
      ["bronze", "Bronze", 7],
      ["silver", "Silver", 30],
    ]);
    expect(text.how.graceSentences(rules)[1]).toBe(
      "If you slip below one, you have 7 days to get back.",
    );
  });

  it("saysNothingAboutDaysWhenTheServerSendsNone", () => {
    expect(text.how.graceSentences([{ key: "iron", name: "Iron" }])).toEqual([
      "You reach a rank the day you meet it and every rank below it.",
      "If a bank needs reconnecting, its numbers can't be checked. Reconnect it or enter it by hand within the same days.",
    ]);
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
      ...text.how.graceSentences(shipped),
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

describe("what a rank asks for", () => {
  it("diamondDescribesAssetsYouCouldLiveOff", () => {
    const diamond: RankView = {
      key: "diamond",
      name: "Diamond",
      params: { spendingMultiple: "1", target: "24000.00" },
    };
    expect(text.ladder.describe(diamond, "USD")).toBe(
      "Assets you could live off: a year of your spending (about $24,000)",
    );
  });

  it("legendDescribesFinancialIndependence", () => {
    const legend: RankView = {
      key: "legend",
      name: "Legend",
      params: { spendingMultiple: "25" },
    };
    expect(text.ladder.describe(legend, "USD")).toBe(
      "Financial independence: assets you could live off: 25 years of your spending",
    );
  });

  it("masterDescribesYearsOfSpending", () => {
    const master: RankView = {
      key: "master",
      name: "Master",
      params: { spendingMultiple: "5", target: "120000.00" },
    };
    expect(text.ladder.describe(master, "USD")).toBe(
      "Assets you could live off: 5 years of your spending (about $120,000)",
    );
  });

  it("anUnknownRankFallsBackToItsName", () => {
    expect(text.ladder.describe({ key: "mythic", name: "Mythic" }, "USD")).toBe(
      "Mythic",
    );
  });
});
