import { describe, expect, it } from "vitest";
import {
  compareGroups,
  type CompareRow,
} from "@/features/reports/compare-rows";
import { fullPeers } from "@/features/reports/peers-fixture";
import { text } from "@/features/reports/text";
import { formatMoney, wholeMoney } from "@/lib/money";
import type { PeersView } from "@/lib/peers";

const row = (view: PeersView, key: string): CompareRow => {
  const found = compareGroups(view, "USD")
    .flatMap((g) => g.rows)
    .find((r) => r.key === key);
  if (!found) throw new Error(`no row ${key}`);
  return found;
};

/** The full fixture with the debt ratios replaced. */
function withRatios(
  ratios: Partial<NonNullable<NonNullable<PeersView["debts"]>["ratios"]>>,
) {
  const view = fullPeers();
  view.debts = { ...view.debts, ratios: { ...view.debts?.ratios, ...ratios } };
  return view;
}

describe("compareGroups", () => {
  it("groupsAndRowsInOrder", () => {
    expect(
      compareGroups(fullPeers(), "USD").map((g) => [
        g.key,
        g.rows.map((r) => r.key),
      ]),
    ).toEqual([
      ["wealth", ["netWorth", "asset-cash"]],
      ["income_spending", ["income", "spending", "saved"]],
      ["debt", ["totalDebt", "debtToIncome", "payments"]],
    ]);
  });

  it("emptyGroupsAreLeftOut", () => {
    const noDebt = compareGroups(fullPeers({ debts: undefined }), "USD");
    expect(noDebt.map((g) => g.key)).toEqual(["wealth", "income_spending"]);

    const fewMonths = compareGroups(
      fullPeers({ income: undefined, spending: undefined, saved: undefined }),
      "USD",
    );
    expect(fewMonths.map((g) => g.key)).toEqual(["wealth", "debt"]);
  });

  it("percentileRow", () => {
    expect(row(fullPeers(), "netWorth")).toMatchObject({
      label: "Net worth",
      // The fixture carries cut points, so the dot sits where $292,605 falls on the curve's axis.
      visual: { kind: "strip" },
      value: "68th",
      words: "percentile",
      tone: "good",
      survey: "SIPP",
      to: "net_worth",
    });
  });

  it("everyRowIsAStrip", () => {
    const rows = compareGroups(fullPeers(), "USD").flatMap((g) => g.rows);
    expect(rows.filter((r) => r.visual == null).map((r) => r.key)).toEqual([
      "saved",
    ]);
    for (const r of rows) if (r.visual) expect(r.visual.kind).toBe("strip");
  });

  it("percentileRowsCarryTheirNumbers", () => {
    const money = (raw: string) => wholeMoney(raw, "USD");
    expect(row(fullPeers(), "netWorth")).toMatchObject({
      visual: {
        youAmount: money("292605.00"),
        // On the curve the 10th sits next to the median, so only its line draws.
        ticks: [
          { amount: "", strong: false },
          { amount: money("135000.00"), strong: true },
          { amount: money("1200000.00"), strong: false },
        ],
      },
      figures: `You're at ${money("292605.00")}. The median is ${money("135000.00")}, the 10th percentile is ${money("4800.00")} and the 90th is ${money("1200000.00")}.`,
    });
  });

  it("aZeroMedianIsOnTheStrip", () => {
    const view = fullPeers();
    view.assets = {
      ...view.assets,
      rows: [
        {
          item: "investments",
          mine: "5000.00",
          standing: {
            kind: "more",
            percent: 70,
            median: "0.00",
            low: "0.00",
            high: "95000.00",
          },
          ownersOnly: false,
        },
      ],
    };
    const r = row(view, "asset-investments");
    expect(r.visual).toMatchObject({
      ticks: [
        { at: 10, amount: wholeMoney("0", "USD") },
        { at: 50, amount: wholeMoney("0", "USD"), strong: true },
        { at: 90 },
      ],
    });
    expect(r.figures).toContain(`median is ${wholeMoney("0", "USD")}`);
  });

  it("debtIsAStrip", () => {
    const view = fullPeers();
    expect(row(view, "totalDebt").visual).toMatchObject({
      kind: "strip",
      youAmount: wholeMoney("12000.00", "USD"),
    });
    const ratio = row(view, "debtToIncome").visual;
    // On the curve 0% sits next to the 40% median, so only its line draws.
    expect(ratio?.ticks.map((t) => t.amount)).toEqual(["", "40%", "300%"]);
    expect(ratio?.youAmount).toBe("15%");
    expect(row(view, "debtToIncome").figures).toBe(
      "You're at 15%. The median is 40%, the 10th percentile is 0% and the 90th is 300%.",
    );
  });

  it("spendingIsAFigureStrip", () => {
    expect(row(fullPeers(), "spending")).toMatchObject({
      visual: {
        kind: "strip",
        position: 70,
        youAmount: formatMoney("3410.00", "USD"),
        ticks: [{ at: 0 }, { at: 80, caption: "Average", strong: true }],
      },
      figures: `You're at ${formatMoney("3410.00", "USD")}. The average is ${formatMoney("3900.00", "USD")}.`,
      value: "13% less",
      words: "than the average",
      tone: "good",
      to: "spending",
    });
  });

  it("incomeLinksToTheIncomeTabAndSavedToCashFlow", () => {
    expect(row(fullPeers(), "income").to).toBe("income");
    expect(row(fullPeers(), "saved").to).toBe("income_spending");
  });

  it("debtVerdicts", () => {
    const view = fullPeers();
    expect(row(view, "totalDebt")).toMatchObject({
      value: "Less than 61%",
      words: "of the group",
      tone: "good",
      survey: "SCF",
      to: "debt",
    });
    expect(row(view, "payments")).toMatchObject({
      value: "More than 52%",
      words: "of the group",
      tone: "neutral",
    });
  });

  it("noneReadsAsNone", () => {
    const view = fullPeers();
    view.assets = {
      ...view.assets,
      rows: [
        {
          item: "investments",
          mine: "0.00",
          standing: { kind: "none", percent: 40 },
          ownersOnly: false,
        },
      ],
    };
    expect(row(view, "asset-investments")).toMatchObject({
      value: "None",
      words: "like 40% of them",
      visual: { kind: "strip", position: 1 },
      tone: "bad",
    });
  });

  it("ownersOnlyGoesInTheDetail", () => {
    const view = fullPeers();
    view.assets = {
      ...view.assets,
      rows: [
        {
          item: "home_equity",
          mine: "90000.00",
          standing: { kind: "more", percent: 55, median: "80000.00" },
          ownersOnly: true,
        },
      ],
    };
    expect(
      row(view, "asset-home_equity").detail.endsWith(text.assets.owners),
    ).toBe(true);
  });

  it("savedVerdict", () => {
    expect(row(fullPeers(), "saved")).toMatchObject({
      visual: null,
      value: "Yes",
      words: "58% of them did",
      tone: "good",
    });
  });

  it("paymentsStripHasNo40Mark", () => {
    // The maintainer, Dec 25, 2026: no 40% mark on the payments strip; the sentence says it.
    const ticksOf = (view: PeersView) => {
      const visual = row(view, "payments").visual;
      return visual?.kind === "strip" ? visual.ticks : [];
    };
    const line = withRatios({
      paymentToIncome: {
        ...fullPeers().debts?.ratios?.paymentToIncome,
        cuts: undefined,
      },
      over40Position: 70,
    });
    for (const view of [fullPeers(), line]) {
      expect(ticksOf(view).map((t) => t.caption)).toEqual([
        expect.any(String),
        "Median",
        expect.any(String),
      ]);
    }
  });

  it("paymentsWithoutAStandingShowTheRatio", () => {
    const view = withRatios({ paymentToIncome: undefined });
    expect(row(view, "payments")).toMatchObject({
      visual: null,
      value: "18%",
      words: "of income",
      tone: "neutral",
    });
  });

  it("debtWithoutAMedianKeepsItsAmount", () => {
    const view = fullPeers();
    view.debts = {
      ...view.debts,
      totalStanding: { kind: "less", percent: 61 },
    };
    expect(row(view, "totalDebt")).toMatchObject({
      visual: { kind: "strip", position: 39, ticks: [] },
      figures: `You're at ${wholeMoney("12000.00", "USD")}.`,
    });
  });
});
