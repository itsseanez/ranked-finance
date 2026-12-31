import { describe, expect, it } from "vitest";
import { hiddenTarget, storedCards } from "@/features/reports/cards";
import { defaultCards, toggleCard } from "@/lib/card-layouts";

describe("report cards", () => {
  it("storedCardsAreMatchedToTheTabsCards", () => {
    expect(storedCards(undefined)).toBeUndefined();
    expect(storedCards({ sections: [] })).toBeUndefined();
    expect(
      storedCards({
        cards: {
          net_worth: [
            { key: "debt", hidden: true },
            { key: "gone", hidden: false },
          ],
          income: [{ key: "by", hidden: false }],
        },
      }),
    ).toEqual({
      net_worth: [
        { key: "net_worth", hidden: false },
        { key: "assets", hidden: false },
        { key: "debt", hidden: true },
      ],
    });
  });

  it("aLinkIsHiddenOnlyWhenItsCardIs", () => {
    const netWorth = defaultCards("reports.net_worth");
    expect(hiddenTarget("debt", netWorth)).toBeNull();
    expect(hiddenTarget("debt", toggleCard(netWorth, "debt"))).toBe("debt");
    expect(hiddenTarget("assets", toggleCard(netWorth, "debt"))).toBeNull();

    const spending = defaultCards("reports.spending");
    expect(hiddenTarget("spending", toggleCard(spending, "pace"))).toBeNull();
    expect(
      hiddenTarget("spending", toggleCard(spending, "where_it_went")),
    ).toBe("where_it_went");
    // Income has no cards of its own.
    expect(hiddenTarget("income", [])).toBeNull();
  });

  it("howYouCompareIsHiddenOnceNoComparisonShows", () => {
    let cards = toggleCard(defaultCards("reports.compare"), "wealth");
    expect(hiddenTarget("compare", cards)).toBeNull();
    cards = toggleCard(toggleCard(cards, "income_spending"), "debt");
    expect(hiddenTarget("compare", cards)).toBe("wealth");
  });
});
