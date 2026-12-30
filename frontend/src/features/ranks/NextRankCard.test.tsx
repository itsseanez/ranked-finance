import { render } from "@testing-library/react";
import { describe, expect, it } from "vitest";
import { NextRankCard } from "@/features/ranks/NextRankCard";
import type { PeersView } from "@/lib/peers";
import type { RanksView } from "@/lib/ranks";

const couples = {
  ageBand: "35_44",
  householdType: "couple",
  unit: "household",
};

const heldGold: RanksView = {
  rank: "gold",
  ladder: [
    { key: "gold", name: "Gold", state: "reached" },
    { key: "platinum", name: "Platinum", state: "next" },
  ],
};

const platinumShare = (group?: typeof couples): PeersView => ({
  usOnly: false,
  rankShares: {
    group: couples,
    shares: [{ rank: "platinum", share: "0.12000", group }],
  },
});

describe("NextRankCard", () => {
  it("namesTheHouseholdsGroup", () => {
    const { container } = render(
      <NextRankCard view={heldGold} peers={platinumShare()} />,
    );
    expect(container).toHaveTextContent("12% of couples 35–44");
  });

  it("namesTheSharesOwnGroupAfterAFallback", () => {
    const { container } = render(
      <NextRankCard
        view={heldGold}
        peers={platinumShare({ ...couples, householdType: "all" })}
      />,
    );
    expect(container).toHaveTextContent("12% of all households 35–44");
    expect(container).not.toHaveTextContent("couples");
  });

  it("showsNothingWithoutAShare", () => {
    const { container } = render(
      <NextRankCard
        view={heldGold}
        peers={{ usOnly: false, rankShares: { group: couples, shares: [] } }}
      />,
    );
    expect(container).toBeEmptyDOMElement();
  });
});
