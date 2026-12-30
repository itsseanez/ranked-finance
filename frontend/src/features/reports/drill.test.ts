import { describe, expect, it } from "vitest";
import {
  bucketFlowDrill,
  categoryDrill,
  flowDrill,
  groupDrill,
  merchantDrill,
  tabFlow,
} from "@/features/reports/drill";
import type { ReportParams } from "@/features/reports/url-state";

const params: ReportParams = {
  period: { kind: "period", unit: "year", at: null },
  scope: "household",
  accountIds: ["a1"],
  categoryKeys: ["food"],
  merchantKeys: [],
};
const shown = { title: "Groceries", total: "$120" };

describe("drill", () => {
  it("aCategoryNarrowsTheFilterToItKeepingTheRest", () => {
    const drill = categoryDrill(params, "food.groceries", shown);
    expect(drill.params).toEqual({
      ...params,
      categoryKeys: ["food.groceries"],
    });
    expect(drill.target).toEqual({ flow: "spending" });
  });

  it("aGroupIsItsKeyOverTheWholePeriod", () => {
    const drill = groupDrill(params, "food", shown);
    expect(drill.params).toBe(params);
    expect(drill.target).toEqual({ groupKey: "food", flow: "spending" });
  });

  it("anIncomeOrSpendingBucketIsThatFlowOverItsDates", () => {
    const income = bucketFlowDrill(
      params,
      { start: "2026-03-01", end: "2026-03-31" },
      "2026-12-25",
      "income",
      shown,
    );
    expect(income.params).toEqual({
      ...params,
      period: { kind: "custom", from: "2026-03-01", to: "2026-03-31" },
    });
    expect(income.target).toEqual({ flow: "income" });
  });

  it("thisWeeksDrillStopsAtToday", () => {
    // The server refuses dates after today, where the report itself ends.
    const filtered = { ...params, merchantKeys: ["costco"] };
    const drill = bucketFlowDrill(
      filtered,
      { start: "2026-12-21", end: "2026-12-27" },
      "2026-12-25",
      "spending",
      shown,
    );
    expect(drill.params).toEqual({
      ...filtered,
      period: { kind: "custom", from: "2026-12-21", to: "2026-12-25" },
    });
    expect(drill.target).toEqual({ flow: "spending" });
  });

  it("aMerchantNarrowsTheMerchantFilter", () => {
    const drill = merchantDrill(params, "costco", shown);
    expect(drill.params.merchantKeys).toEqual(["costco"]);
    expect(drill.params.categoryKeys).toEqual(["food"]);
  });

  it("sankeyNodesDrillByTheirSide", () => {
    expect(flowDrill(params, "source", "income.salary", shown)).toEqual({
      ...shown,
      params: { ...params, categoryKeys: ["income.salary"] },
      target: { flow: "income" },
    });
    expect(flowDrill(params, "use", "food", shown)?.target).toEqual({
      groupKey: "food",
      flow: "spending",
    });
    expect(flowDrill(params, "use", "invested", shown)?.target).toEqual({
      flow: "invested",
    });
  });

  it("computedFlowsOpenNothing", () => {
    for (const key of [
      "kept_in_cash",
      "from_savings",
      "net_refunds",
      "income_reversed",
    ]) {
      expect(flowDrill(params, "use", key, shown)).toBeNull();
    }
  });

  it("eachTabListsItsFlow", () => {
    expect(tabFlow("cash_flow")).toBe("cash_flow");
    expect(tabFlow("spending")).toBe("spending");
    expect(tabFlow("net_worth")).toBeNull();
    expect(tabFlow("compare")).toBeNull();
  });
});
