import { describe, expect, it } from "vitest";
import {
  categoryDrill,
  flowDrill,
  groupDrill,
  merchantDrill,
  monthFlowDrill,
} from "@/features/reports/drill";
import type { ReportParams } from "@/features/reports/url-state";

const params: ReportParams = {
  period: { kind: "period", unit: "year", at: null },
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

  it("aHeatmapCellIsItsGroupAndMonth", () => {
    const drill = groupDrill(params, "food", shown, "2026-03");
    expect(drill.params).toBe(params);
    expect(drill.target).toEqual({
      groupKey: "food",
      flow: "spending",
      month: "2026-03",
    });
  });

  it("anIncomeOrSpendingMonthIsThatFlowInThatMonth", () => {
    const income = monthFlowDrill(params, "2026-03", "income", shown);
    expect(income.params).toBe(params);
    expect(income.target).toEqual({ flow: "income", month: "2026-03" });
    expect(monthFlowDrill(params, "2026-03", "spending", shown).target).toEqual(
      { flow: "spending", month: "2026-03" },
    );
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
      month: undefined,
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
});
