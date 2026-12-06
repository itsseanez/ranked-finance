import { describe, expect, it } from "vitest";
import { transactionItems } from "@/features/accounts/transaction-items";

const row = (id: string, date: string) => ({ id, date, amount: "-1.00" });
const flow = (month: string, moneyIn: string) => ({
  month,
  moneyIn,
  moneyOut: "0.00",
  count: 1,
});

describe("transactionItems", () => {
  it("putsOneHeadingBeforeEachMonthEvenAcrossPages", () => {
    const items = transactionItems([
      {
        items: [row("a", "2026-11-15"), row("b", "2026-10-31")],
        months: [flow("2026-11", "4000.00"), flow("2026-10", "3000.00")],
      },
      {
        items: [row("c", "2026-10-20"), row("d", "2026-09-30")],
        months: [flow("2026-10", "3000.00"), flow("2026-09", "100.00")],
      },
    ]);

    expect(items.map((i) => (i.type === "month" ? i.month : i.row.id))).toEqual(
      ["2026-11", "a", "2026-10", "b", "c", "2026-09", "d"],
    );
    const october = items[2];
    expect(october.type === "month" && october.flow?.moneyIn).toBe("3000.00");
  });

  it("marksTheLastRowOfEachMonth", () => {
    const items = transactionItems([
      {
        items: [
          row("a", "2026-11-15"),
          row("b", "2026-11-01"),
          row("c", "2026-10-31"),
        ],
        months: [],
      },
    ]);

    const last = items.flatMap((i) =>
      i.type === "row" && i.lastInMonth ? [i.row.id] : [],
    );
    expect(last).toEqual(["b", "c"]);
  });
});
