import { render, screen, within } from "@testing-library/react";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { MemoryRouter } from "react-router";
import { describe, expect, it } from "vitest";
import type { RankLine } from "@/features/reports/api";
import { CompareHero } from "@/features/reports/CompareHero";
import { fullPeers } from "@/features/reports/peers-fixture";
import { text } from "@/features/reports/text";
import type { PeersView } from "@/lib/peers";
import { peersQueryKey, ranksQueryKey } from "@/lib/query-keys";
import type { RanksView } from "@/lib/ranks";

const ranks: RanksView = {
  rank: "gold",
  ladder: [
    { key: "silver", name: "Silver" },
    { key: "gold", name: "Gold" },
  ],
};

function renderHero(line: RankLine, peers: PeersView = fullPeers()) {
  const client = new QueryClient({
    defaultOptions: { queries: { retry: false, staleTime: Infinity } },
  });
  client.setQueryData(peersQueryKey, peers);
  client.setQueryData(ranksQueryKey, ranks);
  render(
    <QueryClientProvider client={client}>
      <MemoryRouter>
        <CompareHero line={line} />
      </MemoryRouter>
    </QueryClientProvider>,
  );
  return screen.getByRole("region", { name: "Your rank" });
}

describe("CompareHero", () => {
  it("heroNamesTheRankAndLinksToRanks", () => {
    const hero = renderHero({ held: "gold", changes: [] });

    expect(
      within(hero).getByRole("link", { name: "You hold Gold" }),
    ).toHaveAttribute("href", "/ranks");
    expect(hero).toHaveTextContent("No rank changes in this range.");
  });

  it("heroWithoutARank", () => {
    const hero = renderHero({ held: undefined, changes: [] });

    expect(hero).toHaveTextContent("No rank yet");
  });

  it("heroListsRankChanges", () => {
    const hero = renderHero({
      held: "gold",
      changes: [
        { kind: "earned", rank: "gold", date: "2026-03-03" },
        { kind: "dropped", rank: "silver", date: "2026-05-10" },
      ],
    });

    const items = within(hero).getAllByRole("listitem");
    expect(items[0]).toHaveTextContent(/^Earned Gold on /);
    expect(items[1]).toHaveTextContent(/^Dropped to Silver on /);
    expect(hero).not.toHaveTextContent(text.rank.noChanges);
  });

  it("heroRarityNeedsAShare", () => {
    const withShare = renderHero({ held: "gold", changes: [] });
    expect(withShare).toHaveTextContent(/have reached Gold/);
    // One sentence: the title already names the rank, so no "Gold · " prefix repeats it.
    // Gold scales with spending, so the sentence says each household was measured on its own.
    expect(withShare).toHaveTextContent(
      /About 1 in \d+ .* have reached Gold, measured against their own expenses\./,
    );
    expect(withShare).not.toHaveTextContent(/Gold · /);
  });

  it("heroWithoutAShareStillShows", () => {
    const hero = renderHero(
      { held: "gold", changes: [] },
      fullPeers({ rankShares: undefined }),
    );
    expect(hero).toHaveTextContent("You hold Gold");
    expect(hero).not.toHaveTextContent(/have reached/);
  });
});
