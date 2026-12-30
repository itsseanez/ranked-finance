import { describe, expect, it } from "vitest";
import { REST_SLICE, SLICE_COLORS } from "@/features/reports/chart-style";
import {
  INCOME_DONUT_SLICES,
  incomeBarModel,
  incomeDonut,
  incomeLines,
  incomeTableRows,
  type IncomeLine,
} from "@/features/reports/income-chart";
import { formatMoney } from "@/lib/money";

const line = (key: string, amount: string): IncomeLine => ({
  key,
  amount,
  cents: Math.round(Number(amount) * 100),
});

const usd = (amount: string) => formatMoney(amount, "USD");

describe("incomeLines", () => {
  const income = {
    total: "5100.00",
    unit: "month",
    byCategory: [
      { key: "income.salary", amount: "5000.00" },
      { key: "income.interest", amount: "100.00" },
    ],
    byPayer: [
      {
        merchantKey: "acme",
        merchant: "Acme Corp",
        amount: "5000.00",
        count: 2,
      },
      { amount: "100.00", count: 1 },
    ],
    buckets: [
      {
        start: "2026-11-01",
        end: "2026-11-30",
        byCategory: { "income.salary": "5000.00", "income.interest": "100.00" },
        byPayer: { acme: "5000.00", "": "100.00" },
        total: "5100.00",
      },
      { start: "2026-12-01", end: "2026-12-31" },
    ],
  };

  it("byCategoryKeysByCategory", () => {
    const { lines, buckets } = incomeLines(income, "category");
    expect(lines.map((l) => [l.key, l.cents])).toEqual([
      ["income.salary", 500000],
      ["income.interest", 10000],
    ]);
    expect(buckets[0].values).toEqual(income.buckets[0].byCategory);
    expect(buckets[0].total).toBe("5100.00");
  });

  it("noPayerIsTheEmptyKeyBothInLinesAndBuckets", () => {
    const { lines, buckets } = incomeLines(income, "payer");
    expect(lines).toEqual([
      {
        key: "acme",
        merchant: "Acme Corp",
        amount: "5000.00",
        cents: 500000,
        count: 2,
      },
      { key: "", amount: "100.00", cents: 10000, count: 1 },
    ]);
    expect(buckets[0].values?.[lines[1].key]).toBe("100.00");
  });

  it("aBucketToComeHasNoValues", () => {
    const { buckets } = incomeLines(income, "category");
    expect(buckets[1]).toEqual({
      start: "2026-12-01",
      end: "2026-12-31",
      values: null,
      total: null,
    });
  });
});

describe("incomeDonut", () => {
  it("positiveLinesAreSlicesWithShares", () => {
    const { slices, negatives, netTotal, netTotalCents } = incomeDonut(
      [line("income.salary", "3000.00"), line("income.interest", "1000.00")],
      "4000.00",
    );
    expect(slices.map((s) => [s.key, s.share, s.color])).toEqual([
      ["income.salary", 0.75, SLICE_COLORS[0]],
      ["income.interest", 0.25, SLICE_COLORS[1]],
    ]);
    expect(negatives).toEqual([]);
    expect(netTotal).toBe("4000.00");
    expect(netTotalCents).toBe(400000);
  });

  it("negativeLinesAreKeptAsideNeverDropped", () => {
    const reversed = line("income.other", "-200.00");
    const { slices, negatives, netTotal } = incomeDonut(
      [line("income.salary", "1000.00"), reversed],
      "800.00",
    );
    expect(slices.map((s) => s.key)).toEqual(["income.salary"]);
    // The share is of positive income, so the one slice is the whole ring.
    expect(slices[0].share).toBe(1);
    expect(negatives).toEqual([reversed]);
    // The centre is net income, reversals included.
    expect(netTotal).toBe("800.00");
  });

  it("allNegativeLeavesNoSlices", () => {
    const { slices, negatives, netTotalCents } = incomeDonut(
      [line("income.salary", "-50.00")],
      "-50.00",
    );
    expect(slices).toEqual([]);
    expect(negatives).toHaveLength(1);
    expect(netTotalCents).toBe(-5000);
  });

  it("sevenLinesAllKeepTheirSlice", () => {
    const seven = Array.from({ length: 7 }, (_, i) =>
      line(`c${i}`, `${70 - i}.00`),
    );
    const { slices } = incomeDonut(seven, undefined);
    expect(slices).toHaveLength(7);
    expect(slices.some((s) => s.key == null)).toBe(false);
  });

  it("moreThanSevenFoldIntoOther", () => {
    const eight = Array.from({ length: 8 }, (_, i) =>
      line(`c${i}`, `${80 - i}.00`),
    );
    const { slices, netTotal } = incomeDonut(eight, undefined);
    expect(slices).toHaveLength(INCOME_DONUT_SLICES + 1);
    const other = slices[INCOME_DONUT_SLICES];
    expect(other.key).toBeNull();
    expect(other.color).toBe(REST_SLICE);
    expect(other.rest?.map((l) => l.key)).toEqual(["c6", "c7"]);
    expect(other.amount).toBe("147.00");
    // Without a server total, the lines add up in whole cents.
    expect(netTotal).toBe("612.00");
    const shares = slices.reduce((sum, s) => sum + s.share, 0);
    expect(shares).toBeCloseTo(1);
  });

  it("sortsLargestFirstWhateverTheOrder", () => {
    const { slices } = incomeDonut(
      [line("small", "1.00"), line("big", "9.00")],
      "10.00",
    );
    expect(slices.map((s) => s.key)).toEqual(["big", "small"]);
  });
});

describe("incomeBarModel", () => {
  const bucket = (
    start: string,
    end: string,
    values: Record<string, string> | null,
    total: string | null,
  ) => ({ start, end, values, total });

  it("stacksEachLinePerBucket", () => {
    const { series, rows, hasNegative } = incomeBarModel(
      [line("income.salary", "6000.00"), line("income.interest", "15.50")],
      [
        bucket(
          "2026-10-01",
          "2026-10-31",
          { "income.salary": "3000.00", "income.interest": "15.50" },
          "3015.50",
        ),
        bucket(
          "2026-11-01",
          "2026-11-30",
          { "income.salary": "3000.00" },
          "3000.00",
        ),
      ],
      "month",
      "USD",
    );
    expect(series.map((s) => [s.dataKey, s.key, s.color, s.negative])).toEqual([
      ["s0", "income.salary", SLICE_COLORS[0], false],
      ["s1", "income.interest", SLICE_COLORS[1], false],
    ]);
    expect(rows[0].values).toEqual({ s0: 3000, s1: 15.5 });
    // Flat on the row too, where Recharts reads each series.
    expect(rows[0].s0).toBe(3000);
    expect(rows[0].shown).toEqual({ s0: usd("3000.00"), s1: usd("15.50") });
    expect(rows[0].totalShown).toBe(usd("3015.50"));
    expect(rows[1].values).toEqual({ s0: 3000, s1: 0 });
    expect(rows[1].shown, "only amounts that exist").toEqual({
      s0: usd("3000.00"),
    });
    expect(rows[0].counted).toBe(true);
    expect(hasNegative).toBe(false);
  });

  it("aBucketToComeIsOnTheAxisWithNothingDrawn", () => {
    const { rows } = incomeBarModel(
      [line("income.salary", "100.00")],
      [
        bucket(
          "2026-12-01",
          "2026-12-01",
          { "income.salary": "100.00" },
          "100.00",
        ),
        bucket("2026-12-02", "2026-12-02", null, null),
      ],
      "day",
      "USD",
    );
    expect(rows).toHaveLength(2);
    expect(rows[1].counted).toBe(false);
    expect(rows[1].values).toEqual({ s0: null });
    expect(rows[1].s0).toBeNull();
    expect(rows[1].total).toBeNull();
    expect(rows[1].shown).toEqual({});
  });

  it("aNegativeLineDrawsBelowZero", () => {
    const { series, rows, hasNegative } = incomeBarModel(
      [line("income.salary", "500.00"), line("income.other", "-40.00")],
      [
        bucket(
          "2026-10-01",
          "2026-10-31",
          { "income.salary": "500.00", "income.other": "-40.00" },
          "460.00",
        ),
      ],
      "month",
      "USD",
    );
    expect(series.map((s) => [s.key, s.negative])).toEqual([
      ["income.salary", false],
      ["income.other", true],
    ]);
    expect(rows[0].values).toEqual({ s0: 500, s1: -40 });
    expect(rows[0].shown.s1).toBe(usd("-40.00"));
    expect(hasNegative).toBe(true);
  });

  it("aLineThatNetsToZeroStillGetsASeries", () => {
    // +100 in October, -100 in November: zero over the range, but both bars must show it.
    const { series, rows, hasNegative } = incomeBarModel(
      [line("income.salary", "900.00"), line("income.bonus", "0.00")],
      [
        bucket(
          "2026-10-01",
          "2026-10-31",
          { "income.salary": "450.00", "income.bonus": "100.00" },
          "550.00",
        ),
        bucket(
          "2026-11-01",
          "2026-11-30",
          { "income.salary": "450.00", "income.bonus": "-100.00" },
          "350.00",
        ),
      ],
      "month",
      "USD",
    );
    expect(series.map((s) => s.key)).toEqual(["income.salary", "income.bonus"]);
    expect(series[1].negative).toBe(false);
    expect(rows.map((r) => r.values.s1)).toEqual([100, -100]);
    expect(hasNegative).toBe(true);
  });

  it("incomeDonutKeepsZeroNetActiveLinesInZeroes", () => {
    const { slices, negatives, zeroes, netTotal } = incomeDonut(
      [line("income.salary", "500.00"), line("income.bonus", "0.00")],
      "500.00",
    );
    expect(slices.map((s) => s.key)).toEqual(["income.salary"]);
    expect(negatives).toEqual([]);
    expect(zeroes.map((l) => l.key)).toEqual(["income.bonus"]);
    expect(netTotal).toBe("500.00");
  });

  it("aZeroLineThatNeverMovedHasNoSeries", () => {
    const { series } = incomeBarModel(
      [line("income.salary", "10.00"), line("income.bonus", "0.00")],
      [
        bucket(
          "2026-10-01",
          "2026-10-31",
          { "income.salary": "10.00" },
          "10.00",
        ),
      ],
      "month",
      "USD",
    );
    expect(series.map((s) => s.key)).toEqual(["income.salary"]);
  });

  it("noPayerReadsTheEmptyKey", () => {
    const { series, rows } = incomeBarModel(
      [{ ...line("acme", "300.00"), merchant: "Acme" }, line("", "20.00")],
      [
        bucket(
          "2026-10-01",
          "2026-10-31",
          { acme: "300.00", "": "20.00" },
          "320.00",
        ),
      ],
      "month",
      "USD",
    );
    expect(series[1].key).toBe("");
    expect(rows[0].values).toEqual({ s0: 300, s1: 20 });
  });

  it("moreThanSevenFoldIntoOtherPerBucket", () => {
    const eight = Array.from({ length: 8 }, (_, i) =>
      line(`c${i}`, `${80 - i}.00`),
    );
    const values = Object.fromEntries(eight.map((l) => [l.key, l.amount]));
    const { series, rows } = incomeBarModel(
      eight,
      [bucket("2026-01-01", "2026-12-31", values, "612.00")],
      "year",
      "USD",
    );
    expect(series).toHaveLength(7);
    const other = series[6];
    expect(other).toMatchObject({
      dataKey: "other",
      key: null,
      color: REST_SLICE,
    });
    expect(other.rest?.map((l) => l.key)).toEqual(["c6", "c7"]);
    expect(rows[0].values.other).toBe(147);
    expect(rows[0].shown.other).toBe(usd("147.00"));
  });

  it("weeksAreLabelledByTheirDates", () => {
    const { rows } = incomeBarModel(
      [line("income.salary", "1.00")],
      [bucket("2026-12-07", "2026-12-13", { "income.salary": "1.00" }, "1.00")],
      "week",
      "USD",
    );
    expect(rows[0].label).toMatch(/Dec 7/);
  });
});

describe("incomeTableRows", () => {
  it("listsEveryLineWithItsShareOfPositiveIncome", () => {
    const eight = Array.from({ length: 8 }, (_, i) =>
      line(`c${i}`, `${(i + 1) * 10}.00`),
    );
    const { rows, netTotal } = incomeTableRows(
      [...eight, line("reversed", "-30.00"), line("flat", "0.00")],
      "330.00",
    );
    expect(rows).toHaveLength(10);
    expect(rows[0].key).toBe("c7");
    expect(rows[0].share).toBeCloseTo(80 / 360);
    expect(rows.find((r) => r.key === "reversed")?.share).toBeNull();
    expect(rows.find((r) => r.key === "flat")?.share).toBeNull();
    expect(rows.at(-1)?.key).toBe("reversed");
    expect(netTotal).toBe("330.00");
  });

  it("addsUpTheNetTotalWithoutOne", () => {
    const { netTotal } = incomeTableRows(
      [line("a", "10.10"), line("b", "-0.20")],
      undefined,
    );
    expect(netTotal).toBe("9.90");
  });
});
