import { describe, expect, it } from "vitest";
import {
  cardViewOf,
  defaultCardView,
  defaultView,
  fromSetup,
  move,
  sameLayout,
  sameViews,
  sectionSetup,
  setCardView,
  setHidden,
  setView,
  type SectionState,
} from "@/features/reports/layout";

const sections: SectionState[] = [
  { key: "cash_flow", hidden: false, view: "chart" },
  { key: "spending", hidden: false, view: "bars" },
  { key: "income_spending", hidden: false, view: "chart" },
  { key: "net_worth", hidden: false, view: "chart" },
];
const keys = (list: SectionState[]) => list.map((s) => s.key);

describe("report layout helpers", () => {
  it("moveReordersAndKeepsTheOthersInOrder", () => {
    expect(keys(move(sections, "net_worth", 0))).toEqual([
      "net_worth",
      "cash_flow",
      "spending",
      "income_spending",
    ]);
    expect(keys(move(sections, "cash_flow", 2))).toEqual([
      "spending",
      "income_spending",
      "cash_flow",
      "net_worth",
    ]);
  });

  it("moveToTheSamePlaceChangesNothing", () => {
    expect(keys(move(sections, "spending", 1))).toEqual(keys(sections));
  });

  it("setHiddenAndSetViewChangeACopy", () => {
    const hidden = setHidden(sections, "spending", true);
    const donut = setView(sections, "spending", "donut");
    expect(hidden[1].hidden).toBe(true);
    expect(donut[1].view).toBe("donut");
    expect(sections[1]).toEqual({
      key: "spending",
      hidden: false,
      view: "bars",
    });
    expect(hidden[0]).toBe(sections[0]);
  });

  it("sameLayoutComparesOrderHiddenAndViews", () => {
    expect(sameLayout(sections, [...sections])).toBe(true);
    expect(sameLayout(sections, move(sections, "spending", 0))).toBe(false);
    expect(sameLayout(sections, setHidden(sections, "spending", true))).toBe(
      false,
    );
    expect(sameLayout(sections, setView(sections, "spending", "table"))).toBe(
      false,
    );
  });

  it("fromSetupAppendsNewKeys", () => {
    const old = {
      sections: [
        { key: "net_worth", hidden: true, view: "chart" },
        { key: "spending", hidden: false, view: "bars" },
        { key: "cash_flow", hidden: false, view: "chart" },
        { key: "income_spending", hidden: false, view: "chart" },
      ],
    };
    const result = fromSetup(old);
    expect(keys(result)).toEqual([
      "net_worth",
      "spending",
      "cash_flow",
      "income_spending",
      "compare",
      "income",
      "debt",
      "assets",
    ]);
    expect(result[0].hidden).toBe(true);
    expect(result.slice(4).map((s) => [s.hidden, s.view])).toEqual([
      [false, "list"],
      [false, "bars"],
      [false, "list"],
      [false, "list"],
    ]);
  });

  it("newUserDefaultOrder", () => {
    expect(keys(fromSetup(undefined))).toEqual([
      "compare",
      "cash_flow",
      "spending",
      "income",
      "income_spending",
      "net_worth",
      "debt",
      "assets",
    ]);
    expect(defaultView("debt")).toBe("list");
    expect(defaultView("cash_flow")).toBe("chart");
    expect(defaultView("income")).toBe("bars");
  });
});

describe("card views", () => {
  it("merchantsViewCountsAsAChange", () => {
    const donut = setCardView(sections, "spending", "merchants", "donut");
    expect(donut.find((s) => s.key === "spending")?.cardViews).toEqual({
      merchants: "donut",
    });
    expect(sameViews(sections, donut)).toBe(false);
    expect(sameLayout(sections, donut), "the layout saves it").toBe(false);
    // Missing reads as bars, so an older setup isn't "changed".
    const bars = setCardView(sections, "spending", "merchants", "bars");
    expect(sameViews(sections, bars)).toBe(true);
    expect(sameLayout(sections, bars)).toBe(true);
  });

  it("cardViewsComeFromTheSetup", () => {
    const read = fromSetup({
      sections: [
        {
          key: "spending",
          hidden: false,
          view: "bars",
          cardViews: { merchants: "table" },
        },
      ],
    });
    expect(read.find((s) => s.key === "spending")?.cardViews).toEqual({
      merchants: "table",
    });
  });

  const withIncome: SectionState[] = [
    ...sections,
    { key: "income", hidden: false, view: "bars" },
  ];

  it("incomeByReadsCategoryWhenMissing", () => {
    expect(defaultCardView("by")).toBe("category");
    expect(defaultCardView("merchants")).toBe("bars");
    expect(cardViewOf(withIncome[4], "by")).toBe("category");
    expect(cardViewOf(withIncome[1], "merchants")).toBe("bars");
  });

  it("incomeByPayerCountsAsAChange", () => {
    const payer = setCardView(withIncome, "income", "by", "payer");
    expect(sameViews(withIncome, payer)).toBe(false);
    expect(sameLayout(withIncome, payer), "the layout saves it").toBe(false);
    expect(sectionSetup(payer[4])).toEqual({
      key: "income",
      hidden: false,
      view: "bars",
      cardViews: { by: "payer" },
    });
    // By category is the default: an older setup without it isn't "changed", and it isn't stored.
    const category = setCardView(withIncome, "income", "by", "category");
    expect(sameViews(withIncome, category)).toBe(true);
    expect(sameLayout(withIncome, category)).toBe(true);
    expect(sectionSetup(category[4])).toEqual({
      key: "income",
      hidden: false,
      view: "bars",
    });
  });

  it("incomeViewCountsAsAChange", () => {
    const donut = setView(withIncome, "income", "donut");
    expect(sameViews(withIncome, donut)).toBe(false);
    expect(sameLayout(withIncome, donut)).toBe(false);
  });
});
