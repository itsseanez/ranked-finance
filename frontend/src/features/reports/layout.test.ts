import { describe, expect, it } from "vitest";
import {
  defaultView,
  fromSetup,
  move,
  sameLayout,
  sameViews,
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
      "debt",
      "assets",
    ]);
    expect(result[0].hidden).toBe(true);
    expect(result.slice(4).map((s) => [s.hidden, s.view])).toEqual([
      [false, "list"],
      [false, "list"],
      [false, "list"],
    ]);
  });

  it("newUserDefaultOrder", () => {
    expect(keys(fromSetup(undefined))).toEqual([
      "compare",
      "cash_flow",
      "spending",
      "income_spending",
      "net_worth",
      "debt",
      "assets",
    ]);
    expect(defaultView("debt")).toBe("list");
    expect(defaultView("cash_flow")).toBe("chart");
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
});
