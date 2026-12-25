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
      figures: `You ${money("292605.00")}; median ${money("135000.00")}; 10th ${money("4800.00")}, 90th ${money("1200000.00")}`,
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
    expect(r.figures).toContain(`median ${wholeMoney("0", "USD")}`);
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
      "You 15%; median 40%; 10th 0%, 90th 300%",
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
      figures: `You ${formatMoney("3410.00", "USD")}; average ${formatMoney("3900.00", "USD")}`,
      value: "13% less",
      words: "than the average",
      tone: "good",
      to: "spending",
    });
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

  it("paymentsStripMarks40", () => {
    const ticksOf = (view: PeersView) => {
      const visual = row(view, "payments").visual;
      return visual?.kind === "strip" ? visual.ticks : [];
    };
    // Without cut points the payments row is a line, marked where the server puts 40%.
    const lineRatios = (over40Position?: number) =>
      withRatios({
        paymentToIncome: {
          ...fullPeers().debts?.ratios?.paymentToIncome,
          cuts: undefined,
        },
        over40Position,
      });
    // 93 is within 10 of the 90th tick, so only its line draws.
    expect(ticksOf(lineRatios(93))).toContainEqual(
      expect.objectContaining({ at: 93, caption: "" }),
    );
    expect(ticksOf(lineRatios(70))).toContainEqual(
      expect.objectContaining({ at: 70, amount: "40%", caption: "Stretched" }),
    );
    expect(ticksOf(lineRatios(undefined))).toHaveLength(3);
    // Debt-to-income never gets the mark.
    const dti = row(withRatios({ over40Position: 70 }), "debtToIncome").visual;
    expect(dti?.kind === "strip" ? dti.ticks : []).toHaveLength(3);
  });

  it("paymentsCurveMarks40", () => {
    const view = fullPeers();
    const visual = row(view, "payments").visual;
    if (visual?.kind !== "strip") throw new Error("no strip");
    expect(visual.curve).toBeDefined();
    expect(visual.ticks).toContainEqual(
      expect.objectContaining({ at: Math.round(visual.axis!.at(40)) }),
    );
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
      figures: `You ${wholeMoney("12000.00", "USD")}`,
    });
  });
});
