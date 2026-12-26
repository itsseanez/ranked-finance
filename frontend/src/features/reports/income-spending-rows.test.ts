import { describe, expect, it } from "vitest";
import {
  bucketLabel,
  incomeSpendingRows,
  savedSoFarNeedsDot,
} from "@/features/reports/income-spending-rows";

/** Intl puts thin spaces around the dash of a range; compare with plain ones. */
const plain = (s: string) => s.replace(/\s/g, " ");
const label = (start: string, end: string, unit: string) =>
  plain(bucketLabel({ start, end }, unit));

describe("income and spending buckets", () => {
  it("bucketLabelsNameTheirDates", () => {
    expect(label("2026-12-08", "2026-12-08", "day")).toBe("Dec 8");
    expect(label("2026-10-05", "2026-10-11", "week")).toBe("Oct 5 – 11");
    expect(label("2026-10-26", "2026-11-01", "week")).toBe("Oct 26 – Nov 1");
    // A period's edge can leave a week of one day.
    expect(label("2026-11-30", "2026-11-30", "week")).toBe("Nov 30");
    expect(label("2026-12-01", "2026-12-25", "month")).toBe("December 2026");
    expect(label("2024-06-15", "2024-12-31", "year")).toBe("2024");
  });

  it("daysToComeStayEmptyInsteadOfZero", () => {
    const [today, tomorrow] = incomeSpendingRows(
      [
        {
          start: "2026-12-25",
          end: "2026-12-25",
          income: "0.00",
          spending: "12.50",
          saved: "-12.50",
          savedSoFar: "-20.00",
        },
        { start: "2026-12-26", end: "2026-12-26" },
      ],
      "day",
      "USD",
    );

    expect(today).toMatchObject({ income: 0, spending: 12.5, savedSoFar: -20 });
    expect(today.shown.savedSoFar).toBe("-$20");
    expect(tomorrow).toMatchObject({
      income: null,
      spending: null,
      savedSoFar: null,
    });
  });

  it("aLinesOnlyPointNeedsADot", () => {
    // On the 1st a line has one point, and a line through one point draws nothing.
    const rows = (counted: number) =>
      incomeSpendingRows(
        ["2026-12-01", "2026-12-02", "2026-12-03"].map((d, i) => ({
          start: d,
          end: d,
          ...(i < counted && {
            income: "0.00",
            spending: "5.00",
            saved: "-5.00",
            savedSoFar: "-5.00",
          }),
        })),
        "day",
        "USD",
      );

    expect(savedSoFarNeedsDot(rows(1))).toBe(true);
    expect(savedSoFarNeedsDot(rows(2))).toBe(false);
  });
});
