import { describe, expect, it } from "vitest";
import {
  compareGroups,
  type CompareRow,
} from "@/features/reports/compare-rows";
import { fullPeers } from "@/features/reports/peers-fixture";
import { wholeMoney } from "@/features/reports/peer-figures";
import { text } from "@/features/reports/text";
import { formatMoney } from "@/lib/money";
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
      visual: { kind: "strip", position: 68, median: true },
      value: "68th",
      words: "percentile",
      tone: "good",
      survey: "SIPP",
      to: "net_worth",
    });
  });

  it("spendingBars", () => {
    expect(row(fullPeers(), "spending")).toMatchObject({
      visual: {
        kind: "bars",
        mine: formatMoney("3410.00", "USD"),
        theirs: formatMoney("3900.00", "USD"),
        theirsLabel: "average",
        mineWidth: 87,
        theirsWidth: 100,
      },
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
      visual: { kind: "bars", theirsLabel: "median", mineWidth: 30 },
      survey: "SCF",
      to: "debt",
    });
    expect(row(view, "payments")).toMatchObject({
      value: "More than 52%",
      words: "of the group",
      tone: "neutral",
    });
  });

  it("barsShareOneScale", () => {
    const huge = withRatios({
      paymentToIncomePercent: "1000.00",
      paymentToIncome: { kind: "more", percent: 99, median: "12.0" },
    });
    expect(row(huge, "payments").visual).toMatchObject({
      mineWidth: 100,
      theirsWidth: 1,
    });

    const zero = fullPeers();
    zero.debts = {
      ...zero.debts,
      total: "0.00",
      totalStanding: { kind: "none", percent: 30, median: "40000.00" },
    };
    expect(row(zero, "totalDebt").visual).toMatchObject({
      mineWidth: 0,
      theirsWidth: 100,
    });

    const both = fullPeers();
    both.debts = {
      ...both.debts,
      total: "0.00",
      totalStanding: { kind: "none", percent: 70, median: "0.00" },
    };
    expect(row(both, "totalDebt").visual).toBeNull();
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

  it("paymentsWithoutAStandingShowTheRatio", () => {
    const view = withRatios({ paymentToIncome: undefined });
    expect(row(view, "payments")).toMatchObject({
      visual: null,
      value: "18%",
      words: "of income",
      tone: "neutral",
    });
  });

  it("barsHaveATextEquivalent", () => {
    const view = fullPeers();
    expect(row(view, "totalDebt").figures).toBe(
      `You ${formatMoney("12000", "USD")}, median ${formatMoney("40000", "USD")}`,
    );
    expect(row(view, "payments").figures).toBe("You 18%, median 12%");
    expect(row(view, "saved").figures).toBe("");
  });

  it("debtWithoutAMedianKeepsItsAmount", () => {
    const view = fullPeers();
    view.debts = {
      ...view.debts,
      totalStanding: { kind: "less", percent: 61 },
    };
    expect(row(view, "totalDebt")).toMatchObject({
      visual: null,
      figures: `You ${formatMoney("12000", "USD")}`,
    });
  });

  it("stripsCarryTheAmounts", () => {
    const view = fullPeers();
    // Net worth: the survey's median is known, the household's own amount isn't in the peers data.
    expect(row(view, "netWorth")).toMatchObject({
      visual: {
        kind: "strip",
        median: true,
        medianAmount: wholeMoney("135000.00", "USD"),
        youAmount: undefined,
      },
      figures: `Median ${wholeMoney("135000.00", "USD")}`,
    });
    // An asset item has both.
    expect(row(view, "asset-cash")).toMatchObject({
      visual: {
        kind: "strip",
        youAmount: wholeMoney("20000.00", "USD"),
        medianAmount: wholeMoney("8000.00", "USD"),
      },
      figures: `You ${wholeMoney("20000.00", "USD")}, median ${wholeMoney("8000.00", "USD")}`,
    });
  });

  it("aZeroMedianHasNoAmount", () => {
    const view = fullPeers();
    view.assets = {
      ...view.assets,
      rows: [
        {
          item: "investments",
          mine: "5000.00",
          standing: { kind: "more", percent: 70, median: "0.00" },
          ownersOnly: false,
        },
      ],
    };
    expect(row(view, "asset-investments")).toMatchObject({
      visual: { median: false, medianAmount: undefined },
      figures: `You ${wholeMoney("5000.00", "USD")}`,
    });
  });
});
