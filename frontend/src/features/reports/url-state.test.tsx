import { act, renderHook } from "@testing-library/react";
import type { ReactNode } from "react";
import { MemoryRouter, useLocation } from "react-router";
import { describe, expect, it } from "vitest";
import { CURRENT_MONTH } from "@/features/reports/period";
import {
  filterCount,
  hasFilters,
  hasIncomeBy,
  hasIncomeView,
  hasMerchantsView,
  parseIncomeBy,
  parseIncomeView,
  parseMerchantsView,
  parseReportParams,
  scopeFor,
  toApiSearch,
  toSearch,
  useReportId,
  useIncomeBy,
  useIncomeView,
  useReportParams,
  withIncomeBy,
  withIncomeView,
  withMerchantsView,
  type ReportParams,
} from "@/features/reports/url-state";

const parse = (query: string) => parseReportParams(new URLSearchParams(query));
const periodOf = (query: string) => parse(query).period;

describe("report url state", () => {
  it("merchantsViewInTheUrl", () => {
    const base = new URLSearchParams("period=month&spendingView=donut");
    const donut = withMerchantsView(base, "donut");
    expect(donut.get("merchantsView")).toBe("donut");
    expect(donut.get("spendingView"), "other keys stay").toBe("donut");
    expect(parseMerchantsView(donut)).toBe("donut");
    expect(hasMerchantsView(donut)).toBe(true);

    const bars = withMerchantsView(donut, "bars");
    expect(bars.has("merchantsView"), "bars is left out").toBe(false);
    expect(parseMerchantsView(bars)).toBe("bars");
    expect(hasMerchantsView(bars)).toBe(false);

    const unknown = new URLSearchParams("merchantsView=pie");
    expect(parseMerchantsView(unknown)).toBe("bars");
    expect(hasMerchantsView(unknown)).toBe(false);
  });

  it("incomeViewInTheUrl", () => {
    const base = new URLSearchParams("period=month&spendingView=donut");
    const donut = withIncomeView(base, "donut");
    expect(donut.get("incomeView")).toBe("donut");
    expect(donut.get("spendingView"), "other keys stay").toBe("donut");
    expect(parseIncomeView(donut)).toBe("donut");
    expect(hasIncomeView(donut)).toBe(true);
    expect(parseIncomeView(withIncomeView(base, "table"))).toBe("table");

    const bars = withIncomeView(donut, "bars");
    expect(bars.has("incomeView"), "bars is left out").toBe(false);
    expect(parseIncomeView(bars)).toBe("bars");
    expect(hasIncomeView(bars)).toBe(false);

    const unknown = new URLSearchParams("incomeView=pie");
    expect(parseIncomeView(unknown)).toBe("bars");
    expect(hasIncomeView(unknown)).toBe(false);
  });

  it("incomeByInTheUrl", () => {
    const base = new URLSearchParams("period=year&incomeView=table");
    const payer = withIncomeBy(base, "payer");
    expect(payer.get("incomeBy")).toBe("payer");
    expect(payer.get("incomeView"), "other keys stay").toBe("table");
    expect(parseIncomeBy(payer)).toBe("payer");
    expect(hasIncomeBy(payer)).toBe(true);

    const category = withIncomeBy(payer, "category");
    expect(category.has("incomeBy"), "by category is left out").toBe(false);
    expect(parseIncomeBy(category)).toBe("category");
    expect(hasIncomeBy(category)).toBe(false);

    const unknown = new URLSearchParams("incomeBy=account");
    expect(parseIncomeBy(unknown)).toBe("category");
    expect(hasIncomeBy(unknown)).toBe(false);
  });

  it("incomeHooksWriteTheUrlAndKeepTheRest", () => {
    const { result } = renderAt("/reports?tab=income&period=year", () => ({
      view: useIncomeView(),
      by: useIncomeBy(),
      location: useLocation(),
    }));
    expect(result.current.view[0]).toBe("bars");
    expect(result.current.by[0]).toBe("category");

    act(() => result.current.view[1]("donut"));
    act(() => result.current.by[1]("payer"));

    const search = new URLSearchParams(result.current.location.search);
    expect(search.get("incomeView")).toBe("donut");
    expect(search.get("incomeBy")).toBe("payer");
    expect(search.get("tab")).toBe("income");
    expect(search.get("period")).toBe("year");
    expect(result.current.view[0]).toBe("donut");
    expect(result.current.by[0]).toBe("payer");
  });

  it("scopeRoundTripsInTheUrl", () => {
    const params: ReportParams = { ...parse(""), scope: "me" };

    const search = toSearch(params);

    expect(search.get("scope")).toBe("me");
    expect(parse(search.toString())).toEqual(params);
    expect(toApiSearch(params).get("scope")).toBe("me");
    expect(parse("").scope, "Household is the default").toBe("household");
    expect(toSearch(parse("")).has("scope"), "the default is left out").toBe(
      false,
    );
    expect(parse("scope=nonsense").scope).toBe("household");
  });

  it("aUrlWithoutAScopeOpensInTheRememberedOne", () => {
    const remembered = (query: string) =>
      parseReportParams(new URLSearchParams(query), "me").scope;
    expect(remembered("")).toBe("me");
    expect(remembered("scope=household")).toBe("household");
    // Household written out, so a link chosen in Household opens there for someone who remembers Just me.
    expect(
      toSearch({ ...parse(""), scope: "household" }, "me").get("scope"),
    ).toBe("household");
  });

  it("guestsAlwaysSeeTheHouseholdEvenFromASavedJustMeReport", () => {
    const justMe: ReportParams = { ...parse(""), scope: "me" };
    expect(scopeFor(justMe, false).scope).toBe("household");
    expect(scopeFor(justMe, true).scope).toBe("me");
  });

  it("roundTripsEveryFilter", () => {
    const params: ReportParams = {
      period: { kind: "custom", from: "2026-01-05", to: "2026-03-10" },
      scope: "household",
      accountIds: ["a1", "a2"],
      categoryKeys: ["food", "food.groceries"],
      merchantKeys: ["costco"],
      tagIds: ["t1", "t2"],
      untagged: true,
    };

    const search = toSearch(params);

    expect(search.get("from")).toBe("2026-01-05");
    expect(search.get("to")).toBe("2026-03-10");
    expect(search.getAll("accountId")).toEqual(["a1", "a2"]);
    expect(search.getAll("categoryKey")).toEqual(["food", "food.groceries"]);
    expect(search.getAll("merchantKey")).toEqual(["costco"]);
    expect(search.getAll("tagId")).toEqual(["t1", "t2"]);
    expect(search.get("untagged")).toBe("true");
    expect(toApiSearch(params).toString()).toContain(
      "tagId=t1&tagId=t2&untagged=true",
    );
    expect(parse(search.toString())).toEqual(params);
  });

  it("tagFiltersCountAsFilters", () => {
    // Peer comparisons collapse whenever a filter is on.
    expect(hasFilters(parse(""))).toBe(false);
    expect(hasFilters(parse("tagId=t1"))).toBe(true);
    expect(hasFilters(parse("untagged=true"))).toBe(true);
    expect(hasFilters(parse("untagged=no&tagId="))).toBe(false);
    expect(filterCount(parse("tagId=t1&tagId=t2&untagged=true"))).toBe(3);
  });

  it("roundTripsEachPeriod", () => {
    for (const query of [
      "period=month&at=2026-11",
      "period=quarter&at=2026-Q4",
      "period=year&at=2026",
      "period=quarter",
      "period=year",
    ]) {
      const params = parse(query);
      expect(toSearch(params).toString()).toBe(query);
    }
  });

  it("theCurrentMonthIsTheDefaultAndIsLeftOut", () => {
    expect(periodOf("")).toEqual(CURRENT_MONTH);
    expect(
      toSearch({
        period: CURRENT_MONTH,
        scope: "household",
        accountIds: [],
        categoryKeys: [],
        merchantKeys: [],
        tagIds: [],
        untagged: false,
      }).toString(),
    ).toBe("");
  });

  it("theApiGetsTheRangeKey", () => {
    const search = toApiSearch({
      period: { kind: "period", unit: "quarter", at: "2026-Q3" },
      scope: "household",
      accountIds: ["a1"],
      categoryKeys: [],
      merchantKeys: [],
      tagIds: [],
      untagged: false,
    });
    expect(search.toString()).toBe(
      "range=quarter%3A2026-Q3&scope=household&accountId=a1",
    );
    expect(
      toApiSearch(parse("")).get("range"),
      "the current month is sent, not left to the server's default",
    ).toBe("this_month");
  });

  it("oldLinksMapOntoTheNewPeriods", () => {
    expect(periodOf("range=this_month")).toEqual(CURRENT_MONTH);
    expect(periodOf("range=ytd")).toEqual({
      kind: "period",
      unit: "year",
      at: null,
    });
    expect(periodOf("range=year:2024")).toEqual({
      kind: "period",
      unit: "year",
      at: "2024",
    });
    expect(periodOf("range=custom:2026-01-05..2026-03-10")).toEqual({
      kind: "custom",
      from: "2026-01-05",
      to: "2026-03-10",
    });
    // These two depend on today, which only the server knows: they're sent as they are, and the
    // page swaps in the period the server resolved.
    expect(periodOf("range=last_month")).toEqual({
      kind: "legacy",
      range: "last_month",
    });
    expect(periodOf("range=last_12_months")).toEqual({
      kind: "legacy",
      range: "last_12_months",
    });
  });

  it("invalidValuesFallBackToTheCurrentMonth", () => {
    for (const query of [
      "range=foo",
      "range=year:abc",
      "range=custom:nonsense",
      "period=week",
      "period=month&at=2026-13",
      "period=month&at=2026-Q4",
      "from=2026-01-01",
      "from=yesterday&to=today",
    ]) {
      expect(periodOf(query), query).toEqual(CURRENT_MONTH);
    }
    // A bad anchor keeps the unit and means its current period.
    expect(periodOf("period=quarter&at=2026-Q9")).toEqual({
      kind: "period",
      unit: "quarter",
      at: null,
    });
  });

  it("periodsBefore1900FallBackToTheCurrentMonth", () => {
    // The server refuses these, and the control could never step out of them.
    for (const query of [
      "period=year&at=0000",
      "period=month&at=1899-12",
      "period=quarter&at=1899-Q4",
      "range=year:1899",
      "range=custom:1899-12-31..2026-01-01",
      "from=0002-03-01&to=2026-01-01",
    ]) {
      expect(periodOf(query), query).toEqual(CURRENT_MONTH);
    }
    expect(periodOf("period=year&at=1900")).toEqual({
      kind: "period",
      unit: "year",
      at: "1900",
    });
  });

  it("unknownParamsAreIgnored", () => {
    expect(parse("range=ytd&foo=bar&accountId=&accountId=a1&tab=x")).toEqual({
      period: { kind: "period", unit: "year", at: null },
      scope: "household",
      accountIds: ["a1"],
      categoryKeys: [],
      merchantKeys: [],
      tagIds: [],
      untagged: false,
    });
  });

  it("setParamsKeepsTheTab", () => {
    const { result } = renderAt("/reports?tab=compare", () => ({
      params: useReportParams(),
      location: useLocation(),
    }));
    const [params, setParams] = result.current.params;

    act(() =>
      setParams({
        ...params,
        period: { kind: "period", unit: "year", at: "2025" },
      }),
    );

    const search = new URLSearchParams(result.current.location.search);
    expect(search.get("tab")).toBe("compare");
    expect(search.get("period")).toBe("year");
    expect(search.get("at")).toBe("2025");
  });

  it("setParamsKeepsTheIncomeViewAndSplit", () => {
    const { result } = renderAt(
      "/reports?tab=income&incomeView=table&incomeBy=payer",
      () => ({ params: useReportParams(), location: useLocation() }),
    );
    const [params, setParams] = result.current.params;

    act(() => setParams({ ...params, accountIds: ["a1"] }));

    const search = new URLSearchParams(result.current.location.search);
    expect(search.get("incomeView")).toBe("table");
    expect(search.get("incomeBy")).toBe("payer");
    expect(search.get("tab")).toBe("income");
    expect(search.getAll("accountId")).toEqual(["a1"]);
  });

  it("showWritesAndClearsTheIncomeViewAndSplit", () => {
    const { result } = renderAt(
      "/reports?incomeView=donut&incomeBy=payer",
      () => ({ report: useReportId(), location: useLocation() }),
    );
    const show = result.current.report[1];
    const search = () => new URLSearchParams(result.current.location.search);

    // Older callers leave both out: the defaults clear what the URL had.
    act(() => show("r1", parse(""), "bars", "income"));
    expect(search().has("incomeView")).toBe(false);
    expect(search().has("incomeBy")).toBe(false);

    act(() =>
      show("r2", parse(""), "bars", "income", "bars", "table", "payer"),
    );
    expect(search().get("incomeView")).toBe("table");
    expect(search().get("incomeBy")).toBe("payer");
    expect(search().get("tab")).toBe("income");
  });

  it("showWritesTheSavedReportsTab", () => {
    const { result } = renderAt("/reports?tab=compare", () => ({
      report: useReportId(),
      location: useLocation(),
    }));
    const show = result.current.report[1];
    const search = () => new URLSearchParams(result.current.location.search);

    act(() => show("r1", parse(""), "bars", "net_worth"));
    expect(search().get("report")).toBe("r1");
    expect(search().get("tab")).toBe("net_worth");

    act(() => show(null, parse(""), "bars", null));
    expect(search().has("tab")).toBe(false);
    expect(search().has("report")).toBe(false);
  });
});

function renderAt<T>(path: string, hook: () => T) {
  const wrapper = ({ children }: { children: ReactNode }) => (
    <MemoryRouter initialEntries={[path]}>{children}</MemoryRouter>
  );
  return renderHook(hook, { wrapper });
}
