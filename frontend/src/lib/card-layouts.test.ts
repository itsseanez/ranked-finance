import { describe, expect, it } from "vitest";
import {
  CARD_KEYS,
  defaultCards,
  moveCard,
  reconcileCards,
  reorderCards,
  sameCards,
  showCard,
  toggleCard,
  type CardState,
} from "@/lib/card-layouts";

const cards = (...keys: string[]): CardState[] =>
  keys.map((key) =>
    key.startsWith("-")
      ? { key: key.slice(1), hidden: true }
      : { key, hidden: false },
  );
const DEFAULTS = ["a", "b", "c", "d"];

describe("card layouts", () => {
  // The server pins the same list in CardLayoutPagesTest: change both together.
  it("pagesAndCardsArePinned", () => {
    expect(CARD_KEYS).toEqual({
      home: ["net_worth", "road_to_legend", "compare"],
      "reports.cash_flow": ["cash_flow", "income_spending"],
      "reports.spending": ["where_it_went", "merchants", "pace", "compared"],
      "reports.net_worth": ["net_worth", "assets", "debt"],
      "reports.compare": ["rank", "wealth", "income_spending", "debt"],
    });
  });

  it("noStoredLayoutIsTheDefaultWithEverythingShown", () => {
    expect(reconcileCards(undefined, DEFAULTS)).toEqual(
      cards("a", "b", "c", "d"),
    );
    expect(defaultCards("home")).toEqual(
      cards("net_worth", "road_to_legend", "compare"),
    );
  });

  it("storedOrderAndHiddenAreKept", () => {
    expect(reconcileCards(cards("d", "-b", "a", "-c"), DEFAULTS)).toEqual(
      cards("d", "-b", "a", "-c"),
    );
  });

  it("unknownAndRepeatedCardsAreDropped", () => {
    expect(
      reconcileCards(
        [...cards("d", "gone", "-c", "b", "a", "c"), { hidden: true }],
        DEFAULTS,
      ),
    ).toEqual(cards("d", "-c", "b", "a"));
  });

  it("newCardsGoInAtTheirDefaultPlaceShown", () => {
    expect(reconcileCards(cards("d", "-c", "a"), DEFAULTS)).toEqual(
      cards("d", "b", "-c", "a"),
    );
    expect(reconcileCards(cards("-b"), DEFAULTS)).toEqual(
      cards("a", "-b", "c", "d"),
    );
  });

  it("moveUpAndDownStopAtTheEnds", () => {
    const list = cards("a", "-b", "c");
    expect(moveCard(list, "b", -1)).toEqual(cards("-b", "a", "c"));
    expect(moveCard(list, "b", 1)).toEqual(cards("a", "c", "-b"));
    expect(moveCard(list, "a", -1)).toEqual(list);
    expect(moveCard(list, "c", 1)).toEqual(list);
    expect(moveCard(list, "nope", 1)).toEqual(list);
    expect(list, "the original is untouched").toEqual(cards("a", "-b", "c"));
  });

  it("reorderMovesOneCardAndIgnoresPlacesOffTheList", () => {
    const list = cards("a", "b", "c");
    expect(reorderCards(list, 0, 2)).toEqual(cards("b", "c", "a"));
    expect(reorderCards(list, 2, 0)).toEqual(cards("c", "a", "b"));
    expect(reorderCards(list, 0, 3)).toEqual(list);
    expect(reorderCards(list, -1, 0)).toEqual(list);
  });

  it("toggleAndShowKeepTheCardsPlace", () => {
    const list = cards("a", "-b");
    expect(toggleCard(list, "a")).toEqual(cards("-a", "-b"));
    expect(toggleCard(list, "b")).toEqual(cards("a", "b"));
    expect(showCard(list, "b")).toEqual(cards("a", "b"));
    expect(showCard(list, "a")).toEqual(list);
  });

  it("sameCardsComparesOrderAndHidden", () => {
    expect(sameCards(cards("a", "-b"), cards("a", "-b"))).toBe(true);
    expect(sameCards(cards("a", "b"), cards("b", "a"))).toBe(false);
    expect(sameCards(cards("a", "b"), cards("a", "-b"))).toBe(false);
    expect(sameCards(cards("a"), cards("a", "b"))).toBe(false);
  });
});
