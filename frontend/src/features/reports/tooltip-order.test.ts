import { describe, expect, it } from "vitest";
import {
  byPlottedValue,
  byStackedPosition,
} from "@/features/reports/tooltip-order";

describe("hover tooltip order", () => {
  it("lists a stack top to bottom with the line where its value falls", () => {
    // Series order is bottom-first: cash, investments, then debts below zero.
    const row = {
      cash: 1000,
      investments: 5000,
      credit_cards: -500,
      loans: -20000,
      value: -14500,
    };
    const order = byStackedPosition(
      ["cash", "investments", "credit_cards", "loans"],
      "value",
    );
    const keys = ["cash", "investments", "credit_cards", "loans", "value"];
    const sorted = [...keys].sort(
      (a, b) =>
        order({ dataKey: a, payload: row }) -
        order({ dataKey: b, payload: row }),
    );
    // Investments sit on top of cash. The line (-14,500) falls inside the loans band
    // (-20,500 to -500); bands are placed by their midpoint (-10,500), so the line comes after it.
    expect(sorted).toEqual([
      "investments",
      "cash",
      "credit_cards",
      "loans",
      "value",
    ]);
  });

  it("puts the line above a band whose middle is lower than the line", () => {
    const row = { cash: 100, loans: -1000, value: -300 };
    const order = byStackedPosition(["cash", "loans"], "value");
    const sorted = ["cash", "loans", "value"].sort(
      (a, b) =>
        order({ dataKey: a, payload: row }) -
        order({ dataKey: b, payload: row }),
    );
    expect(sorted).toEqual(["cash", "value", "loans"]);
  });

  it("sorts plain series by plotted value, highest first", () => {
    const row = { income: 3000, spending: 500 };
    const sorted = ["spending", "income"].sort(
      (a, b) =>
        byPlottedValue()({ dataKey: a, payload: row }) -
        byPlottedValue()({ dataKey: b, payload: row }),
    );
    expect(sorted).toEqual(["income", "spending"]);
  });
});
