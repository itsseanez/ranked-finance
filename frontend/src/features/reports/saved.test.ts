import { describe, expect, it } from "vitest";
import type { ReportCards } from "@/features/reports/cards";
import { move, setHidden, setView } from "@/features/reports/layout";
import {
  fromSetup,
  isDirty,
  opensRelative,
  periodLine,
  savedReportPath,
  toSetup,
  type ReportState,
} from "@/features/reports/saved";

import { defaultCards, moveCard, toggleCard } from "@/lib/card-layouts";

const TODAY = "2026-12-22";

const state: ReportState = {
  period: { kind: "period", unit: "month", at: null },
  scope: "household",
  tab: null,
  filters: {
    accounts: ["a1"],
    categories: ["food"],
    merchants: ["starbucks"],
    tags: ["t1"],
    untagged: true,
  },
  sections: [
    { key: "net_worth", hidden: false, view: "table" },
    { key: "spending", hidden: false, view: "donut" },
    { key: "income", hidden: false, view: "bars" },
    { key: "cash_flow", hidden: true, view: "chart" },
    { key: "income_spending", hidden: false, view: "chart" },
    { key: "compare", hidden: false, view: "list" },
    { key: "debt", hidden: false, view: "list" },
    { key: "assets", hidden: false, view: "list" },
  ],
};

describe("saved report setups", () => {
  it("cardViewsRoundTrip", () => {
    const withMerchants: ReportState = {
      ...state,
      sections: state.sections.map((s) =>
        s.key === "spending" ? { ...s, cardViews: { merchants: "donut" } } : s,
      ),
    };
    const setup = toSetup(withMerchants, { today: TODAY });
    expect(
      setup.sections?.find((s) => s.key === "spending")?.cardViews,
    ).toEqual({ merchants: "donut" });
    expect(fromSetup(setup)).toEqual(withMerchants);
    expect(
      isDirty(state, setup, TODAY),
      "only the merchants view differs",
    ).toBe(true);
    expect(isDirty(withMerchants, setup, TODAY)).toBe(false);
    expect(savedReportPath({ id: "r1", name: "R", setup })).toContain(
      "merchantsView=donut",
    );
  });

  it("toSetupAndFromSetupRoundTrip", () => {
    const relative = toSetup(state, { today: TODAY });
    expect(relative.period).toEqual({ kind: "relative", unit: "month" });
    expect(fromSetup(relative)).toEqual(state);

    const november: ReportState = {
      ...state,
      period: { kind: "period", unit: "month", at: "2026-11" },
    };
    const fixed = toSetup(november, { today: TODAY });
    expect(fixed.period).toEqual({ kind: "fixed", range: "month:2026-11" });
    expect(fromSetup(fixed)).toEqual(november);

    const custom: ReportState = {
      ...state,
      period: { kind: "custom", from: "2026-01-05", to: "2026-02-10" },
    };
    expect(fromSetup(toSetup(custom, { today: TODAY }))).toEqual(custom);
    const quarter: ReportState = {
      ...state,
      period: { kind: "period", unit: "quarter", at: "2025-Q3" },
    };
    expect(fromSetup(toSetup(quarter, { today: TODAY }))).toEqual(quarter);
  });

  it("savedReportRestoresScope", () => {
    const justMe: ReportState = { ...state, scope: "me" };
    const setup = toSetup(justMe, { today: TODAY });
    expect(setup.scope).toBe("me");
    expect(fromSetup(setup)).toEqual(justMe);
    expect(isDirty({ ...justMe, scope: "household" }, setup, TODAY)).toBe(true);

    const { scope: _old, ...beforeScopes } = toSetup(state, { today: TODAY });
    expect(fromSetup(beforeScopes).scope, "older reports are Household").toBe(
      "household",
    );
  });

  it("keepingTheCurrentPeriodFixesItToTheConcreteDates", () => {
    expect(toSetup(state, { today: TODAY, relative: false }).period).toEqual({
      kind: "fixed",
      range: "month:2026-12",
    });
  });

  it("isDirtyIsFalseRightAfterOpening", () => {
    const stored = toSetup(state, { today: TODAY });
    expect(isDirty(fromSetup(stored), stored, TODAY)).toBe(false);
  });

  it("isDirtyIsTrueAfterAnyChange", () => {
    const stored = toSetup(state, { today: TODAY });
    const opened = fromSetup(stored);
    const changed: ReportState[] = [
      { ...opened, period: { kind: "period", unit: "month", at: "2026-11" } },
      { ...opened, filters: { ...opened.filters, accounts: ["a1", "a2"] } },
      { ...opened, filters: { ...opened.filters, tags: [] } },
      { ...opened, filters: { ...opened.filters, untagged: false } },
      { ...opened, sections: setView(opened.sections, "spending", "bars") },
    ];
    for (const current of changed)
      expect(isDirty(current, stored, TODAY)).toBe(true);
  });

  it("aReportSavedBeforeTagsOpensWithoutThem", () => {
    const { filters, ...rest } = toSetup(state, { today: TODAY });
    const old = { ...rest, filters: { accounts: filters?.accounts } };
    expect(fromSetup(old).filters).toMatchObject({ tags: [], untagged: false });
    expect(isDirty(fromSetup(old), old, TODAY)).toBe(false);
  });

  it("savedReportPathCarriesTheTagFilters", () => {
    const setup = toSetup(state, { today: TODAY });
    expect(savedReportPath({ id: "r1", name: "R", setup })).toContain(
      "tagId=t1&untagged=true",
    );
  });

  it("filterOrderDoesNotMakeItDirty", () => {
    const stored = toSetup(
      { ...state, filters: { ...state.filters, accounts: ["a1", "a2"] } },
      { today: TODAY },
    );
    const current = {
      ...fromSetup(stored),
      filters: { ...state.filters, accounts: ["a2", "a1"] },
    };
    expect(isDirty(current, stored, TODAY)).toBe(false);
  });

  it("aRelativeMonthReportStaysCleanAsTheCalendarMoves", () => {
    const stored = toSetup(state, { today: TODAY });
    const opened = fromSetup(stored);
    expect(isDirty(opened, stored, "2027-01-03")).toBe(false);
    // Stepping back and forward again writes the current month out, which is still the same.
    const january = {
      ...opened,
      period: { kind: "period", unit: "month", at: "2027-01" } as const,
    };
    expect(isDirty(january, stored, "2027-01-03")).toBe(false);
    expect(isDirty(january, stored, "2027-02-01")).toBe(true);
  });

  it("aFixedReportMatchesItsOwnDatesHoweverTheyAreWritten", () => {
    const stored = toSetup(state, { today: TODAY, relative: false });
    expect(isDirty(state, stored, TODAY)).toBe(false);
    expect(isDirty(state, stored, "2027-01-03")).toBe(true);
  });

  it("theDefaultChoiceAndItsLine", () => {
    const current = state.period;
    const past = { kind: "period", unit: "month", at: "2026-11" } as const;
    const custom = {
      kind: "custom",
      from: "2026-01-05",
      to: "2026-02-10",
    } as const;
    expect(opensRelative(current, TODAY)).toBe(true);
    expect(opensRelative(past, TODAY)).toBe(false);
    expect(opensRelative(custom, TODAY)).toBe(false);
    expect(periodLine(current, true, TODAY)).toBe("Opens to the current month");
    expect(
      periodLine({ kind: "period", unit: "quarter", at: null }, true, TODAY),
    ).toBe("Opens to the current quarter");
    expect(periodLine(past, false, TODAY)).toBe("Always November 2026");
    expect(periodLine(current, false, TODAY)).toBe("Always December 2026");
  });

  it("toSetupAndFromSetupKeepTheTab", () => {
    const compare: ReportState = { ...state, tab: "compare" };
    const setup = toSetup(compare, { today: TODAY });
    expect(setup.tab).toBe("compare");
    expect(fromSetup(setup)).toEqual(compare);

    expect("tab" in toSetup(state, { today: TODAY })).toBe(false);
  });

  it("switchingTabsIsNotAnEdit", () => {
    const stored = toSetup({ ...state, tab: "compare" }, { today: TODAY });
    expect(
      isDirty({ ...fromSetup(stored), tab: "spending" }, stored, TODAY),
    ).toBe(false);
  });

  it("orderAndHiddenNoLongerCount", () => {
    const stored = toSetup(state, { today: TODAY });
    const opened = fromSetup(stored);
    expect(
      isDirty(
        { ...opened, sections: move(opened.sections, "spending", 0) },
        stored,
        TODAY,
      ),
    ).toBe(false);
    expect(
      isDirty(
        { ...opened, sections: setHidden(opened.sections, "net_worth", true) },
        stored,
        TODAY,
      ),
    ).toBe(false);
    expect(
      isDirty(
        { ...opened, sections: setView(opened.sections, "spending", "bars") },
        stored,
        TODAY,
      ),
    ).toBe(true);
  });

  it("openingAnOldSavedReportOpensCashFlow", () => {
    // No tab: the page opens DEFAULT_TAB, never the remembered one (ReportsPage asserts that).
    const { tab: _, ...setupWithoutTab } = toSetup(
      { ...state, tab: "spending" },
      { today: TODAY },
    );
    expect(fromSetup(setupWithoutTab).tab).toBeNull();
    expect(fromSetup({ ...setupWithoutTab, tab: "nope" }).tab).toBeNull();
  });

  it("savedReportPathIncludesTheTab", () => {
    const setup = toSetup({ ...state, tab: "spending" }, { today: TODAY });
    const path = savedReportPath({ id: "r1", name: "Flows", setup });
    expect(new URLSearchParams(path.split("?")[1]).get("tab")).toBe("spending");
  });

  const withIncome = (view: string, by?: string): ReportState => ({
    ...state,
    tab: "income",
    sections: state.sections.map((s) =>
      s.key === "income" ? { ...s, view, ...(by && { cardViews: { by } }) } : s,
    ),
  });

  it("incomeViewAndSplitRoundTrip", () => {
    const donutByPayer = withIncome("donut", "payer");
    const setup = toSetup(donutByPayer, { today: TODAY });
    const income = setup.sections?.find((s) => s.key === "income");
    expect(income?.view).toBe("donut");
    expect(income?.cardViews).toEqual({ by: "payer" });
    expect(setup.tab).toBe("income");
    expect(fromSetup(setup)).toEqual(donutByPayer);
    expect(isDirty(donutByPayer, setup, TODAY)).toBe(false);
  });

  it("byCategoryIsTheDefaultAndIsLeftOut", () => {
    const setup = toSetup(withIncome("bars", "category"), { today: TODAY });
    const income = setup.sections?.find((s) => s.key === "income");
    expect(income).toEqual({ key: "income", hidden: false, view: "bars" });
    // An older report without the split reads as By category, so it isn't dirty.
    expect(isDirty(withIncome("bars", "category"), setup, TODAY)).toBe(false);
    expect(isDirty(withIncome("bars"), setup, TODAY)).toBe(false);
  });

  it("changingTheIncomeViewOrSplitMakesItDirty", () => {
    const stored = toSetup(withIncome("bars"), { today: TODAY });
    expect(isDirty(withIncome("table"), stored, TODAY)).toBe(true);
    expect(isDirty(withIncome("bars", "payer"), stored, TODAY)).toBe(true);
  });

  it("savedReportPathCarriesTheIncomeViewAndSplit", () => {
    const setup = toSetup(withIncome("table", "payer"), { today: TODAY });
    const path = savedReportPath({ id: "r1", name: "Income", setup });
    const search = new URLSearchParams(path.split("?")[1]);
    expect(search.get("tab")).toBe("income");
    expect(search.get("incomeView")).toBe("table");
    expect(search.get("incomeBy")).toBe("payer");
    expect(search.get("report")).toBe("r1");

    // The defaults stay out of the address.
    const plain = savedReportPath({
      id: "r2",
      name: "Plain",
      setup: toSetup(withIncome("bars"), { today: TODAY }),
    });
    expect(plain).not.toContain("incomeView");
    expect(plain).not.toContain("incomeBy");
  });

  const defaults: ReportCards = {
    cash_flow: defaultCards("reports.cash_flow"),
    spending: defaultCards("reports.spending"),
    net_worth: defaultCards("reports.net_worth"),
    compare: defaultCards("reports.compare"),
  };

  it("cardsRoundTripForEveryTab", () => {
    const withCards: ReportState = {
      ...state,
      cards: {
        ...defaults,
        spending: toggleCard(defaults.spending, "merchants"),
        compare: moveCard(defaults.compare, "debt", -1),
      },
    };
    const setup = toSetup(withCards, { today: TODAY });

    expect(setup.cards).toEqual(withCards.cards);
    expect(fromSetup(setup)).toEqual(withCards);
    expect(isDirty(withCards, setup, TODAY)).toBe(false);
  });

  it("anyTabsCardsMakeItDirty", () => {
    const stored = toSetup({ ...state, cards: defaults }, { today: TODAY });
    for (const cards of [
      { ...defaults, spending: toggleCard(defaults.spending, "pace") },
      { ...defaults, net_worth: moveCard(defaults.net_worth, "debt", -1) },
    ])
      expect(isDirty({ ...state, cards }, stored, TODAY)).toBe(true);
  });

  it("aReportWithoutCardsIsComparedWithYourLayout", () => {
    const stored = toSetup(state, { today: TODAY });
    const yours = {
      ...defaults,
      net_worth: toggleCard(defaults.net_worth, "debt"),
    };

    expect(stored.cards).toBeUndefined();
    expect(isDirty({ ...state, cards: yours }, stored, TODAY, yours)).toBe(
      false,
    );
    expect(isDirty({ ...state, cards: defaults }, stored, TODAY, yours)).toBe(
      true,
    );
  });
});
