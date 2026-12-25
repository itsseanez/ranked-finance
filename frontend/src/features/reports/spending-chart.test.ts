import { describe, expect, it } from "vitest";
import {
  barRows,
  donutSlices,
  merchantSlices,
} from "@/features/reports/spending-chart";
import {
  parseSpendingView,
  withSpendingView,
} from "@/features/reports/url-state";

const g = (key: string, amount: string, previous = "0") => ({
  key,
  amount,
  previous,
});

describe("barRows", () => {
  it("sorts groups largest first and gives each its share of spending", () => {
    const rows = barRows([g("food", "100.00"), g("home", "300.00")]);
    expect(rows.map((r) => r.key)).toEqual(["home", "food"]);
    expect(rows.map((r) => r.share)).toEqual([0.75, 0.25]);
  });

  it("keeps a net-refund group last with no share, and leaves out zero groups", () => {
    const rows = barRows([
      g("shopping", "-50.00"),
      g("food", "100.00"),
      g("travel", "0.00"),
    ]);
    expect(rows.map((r) => r.key)).toEqual(["food", "shopping"]);
    expect(rows[1]).toMatchObject({ cents: -5000, share: null });
  });

  it("scales bars to the largest of this period and the previous one", () => {
    const rows = barRows([g("food", "100.00", "400.00"), g("home", "200.00")]);
    expect(rows[0]).toMatchObject({ key: "home", width: 0.5 });
    expect(rows[1]).toMatchObject({
      key: "food",
      width: 0.25,
      previousWidth: 1,
    });
  });
});

describe("donutSlices", () => {
  it("keeps the six largest groups and adds the rest up as Other, in cents", () => {
    const groups = ["a", "b", "c", "d", "e", "f", "g", "h"].map((k, i) =>
      g(k, `${(80 - i * 10).toFixed(2)}`),
    );
    // a 80, b 70, c 60, d 50, e 40, f 30 | g 20.10 + h 10.20 below
    groups[6] = g("g", "20.10");
    groups[7] = g("h", "10.20");
    const { slices } = donutSlices(groups);
    expect(slices.map((s) => s.key)).toEqual([
      "a",
      "b",
      "c",
      "d",
      "e",
      "f",
      null,
    ]);
    expect(slices[6]).toMatchObject({ amount: "30.30", cents: 3030 });
    const total = slices.reduce((sum, s) => sum + s.share, 0);
    expect(total).toBeCloseTo(1, 10);
  });

  it("does not add an Other slice for a single leftover group", () => {
    const groups = ["a", "b", "c", "d", "e", "f", "g"].map((k) =>
      g(k, "10.00"),
    );
    const { slices } = donutSlices(groups);
    expect(slices).toHaveLength(7);
    expect(slices.every((s) => s.key !== null)).toBe(true);
  });

  it("leaves out net-refund groups and counts them, since a slice can't be negative", () => {
    const { slices, leftOut } = donutSlices([
      g("food", "100.00"),
      g("shopping", "-20.00"),
    ]);
    expect(slices.map((s) => s.key)).toEqual(["food"]);
    expect(slices[0].share).toBe(1);
    expect(leftOut).toBe(1);
  });
});

describe("spending view in the URL", () => {
  it("defaults to bars and ignores unknown values", () => {
    expect(parseSpendingView(new URLSearchParams())).toBe("bars");
    expect(parseSpendingView(new URLSearchParams("spendingView=pie"))).toBe(
      "bars",
    );
    expect(parseSpendingView(new URLSearchParams("spendingView=donut"))).toBe(
      "donut",
    );
  });

  it("writes the view next to the other params and leaves bars out", () => {
    const base = new URLSearchParams("range=ytd&accountId=a");
    expect(withSpendingView(base, "table").toString()).toBe(
      "range=ytd&accountId=a&spendingView=table",
    );
    const back = withSpendingView(
      new URLSearchParams("range=ytd&spendingView=table"),
      "bars",
    );
    expect(back.toString()).toBe("range=ytd");
  });
});

describe("merchantSlices", () => {
  const m = (merchantKey: string, spending: string, merchant?: string) => ({
    merchantKey,
    merchant,
    spending,
    count: 1,
  });
  const groups = [g("food", "600.00"), g("home", "400.00")];

  it("merchantsThenEverythingElse", () => {
    const { slices, leftOut } = merchantSlices(
      [m("costco", "300.00", "Costco"), m("shell", "100.00")],
      groups,
    );
    expect(slices).toEqual([
      {
        key: "costco",
        name: "Costco",
        amount: "300.00",
        cents: 30000,
        share: 0.3,
      },
      {
        key: "shell",
        name: "shell",
        amount: "100.00",
        cents: 10000,
        share: 0.1,
      },
      { key: null, name: "", amount: "600.00", cents: 60000, share: 0.6 },
    ]);
    expect(leftOut).toBe(0);
  });

  it("netRefundMerchantsAreLeftOut", () => {
    const { slices, leftOut } = merchantSlices(
      [m("costco", "300.00"), m("returns", "-20.00")],
      groups,
    );
    expect(slices.map((s) => s.key)).toEqual(["costco", null]);
    expect(leftOut).toBe(1);
  });

  it("noPositiveMerchantsIsEmpty", () => {
    expect(
      merchantSlices([m("returns", "-20.00"), m("zero", "0.00")], groups),
    ).toEqual({
      slices: [],
      leftOut: 1,
    });
    expect(merchantSlices([], groups).slices).toEqual([]);
  });

  it("noEverythingElseWhenMerchantsCoverIt", () => {
    const { slices } = merchantSlices(
      [m("costco", "600.00"), m("rent", "400.00")],
      groups,
    );
    expect(slices.map((s) => s.key)).toEqual(["costco", "rent"]);
    expect(slices.map((s) => s.share)).toEqual([0.6, 0.4]);
  });
});
