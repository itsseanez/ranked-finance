import { describe, expect, it } from "vitest";
import {
  DEFAULT_RANGE,
  parseReportParams,
  toSearch,
  type ReportParams,
} from "@/features/reports/url-state";

describe("report url state", () => {
  it("roundTripsEveryFilter", () => {
    const params: ReportParams = {
      range: "custom:2026-01-05..2026-03-10",
      accountIds: ["a1", "a2"],
      categoryKeys: ["food", "food.groceries"],
      merchantKeys: ["costco"],
    };

    const search = toSearch(params);

    expect(search.getAll("accountId")).toEqual(["a1", "a2"]);
    expect(search.getAll("categoryKey")).toEqual(["food", "food.groceries"]);
    expect(search.getAll("merchantKey")).toEqual(["costco"]);
    expect(parseReportParams(new URLSearchParams(search.toString()))).toEqual(
      params,
    );
  });

  it("defaultRangeIsOmitted", () => {
    const search = toSearch({
      range: DEFAULT_RANGE,
      accountIds: [],
      categoryKeys: [],
      merchantKeys: [],
    });

    expect(search.toString()).toBe("");
    expect(parseReportParams(new URLSearchParams()).range).toBe(DEFAULT_RANGE);
  });

  it("unknownParamsAreIgnored", () => {
    const parsed = parseReportParams(
      new URLSearchParams("range=ytd&foo=bar&accountId=&accountId=a1&tab=x"),
    );

    expect(parsed).toEqual({
      range: "ytd",
      accountIds: ["a1"],
      categoryKeys: [],
      merchantKeys: [],
    });
  });
});
