import { describe, expect, it } from "vitest";
import { dayItems } from "@/features/reports/transaction-days";

const row = (id: string, date: string) => ({ id, date, amount: "-1.00" });

describe("dayItems", () => {
  it("groupsRowsUnderTheirDay", () => {
    const items = dayItems([
      {
        items: [
          row("a", "2026-11-05"),
          row("b", "2026-11-05"),
          row("c", "2026-11-03"),
        ],
        days: [
          { date: "2026-11-05", total: "-2.00" },
          { date: "2026-11-03", total: "-1.00" },
        ],
      },
    ]);

    expect(items).toEqual([
      { type: "day", date: "2026-11-05", total: "-2.00" },
      { type: "row", row: row("a", "2026-11-05"), lastInGroup: false },
      { type: "row", row: row("b", "2026-11-05"), lastInGroup: true },
      { type: "day", date: "2026-11-03", total: "-1.00" },
      { type: "row", row: row("c", "2026-11-03"), lastInGroup: true },
    ]);
  });

  it("aDayAcrossTwoPagesGetsOneHeading", () => {
    const items = dayItems([
      {
        items: [row("a", "2026-11-05"), row("b", "2026-11-05")],
        days: [{ date: "2026-11-05", total: "-25.00" }],
      },
      {
        items: [row("c", "2026-11-05"), row("d", "2026-11-04")],
        days: [
          { date: "2026-11-05", total: "-25.00" },
          { date: "2026-11-04", total: "-1.00" },
        ],
      },
    ]);

    expect(
      items.map((item) =>
        item.type === "day"
          ? `${item.date}:${item.total}`
          : `${item.row.id}:${item.lastInGroup}`,
      ),
    ).toEqual([
      "2026-11-05:-25.00",
      "a:false",
      "b:false",
      "c:true",
      "2026-11-04:-1.00",
      "d:true",
    ]);
  });
});
