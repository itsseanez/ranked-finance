import { render, screen, within } from "@testing-library/react";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { MemoryRouter } from "react-router";
import { describe, expect, it } from "vitest";
import type { RankLine } from "@/features/reports/api";
import { CompareHero } from "@/features/reports/CompareHero";
import { couples, fullPeers } from "@/features/reports/peers-fixture";
import { text } from "@/features/reports/text";
import type { PeersView } from "@/lib/peers";
import { peersQueryKey, ranksQueryKey } from "@/lib/query-keys";
import type { RanksView } from "@/lib/ranks";

const ranks: RanksView = {
  rank: "gold",
  ladder: [
    { key: "silver", name: "Silver" },
    { key: "gold", name: "Gold", params: { spendingMonths: "3" } },
  ],
};

function renderHero(
  line: RankLine,
  peers: PeersView = fullPeers(),
  view: RanksView = ranks,
) {
  const client = new QueryClient({
    defaultOptions: { queries: { retry: false, staleTime: Infinity } },
  });
  client.setQueryData(peersQueryKey, peers);
  client.setQueryData(ranksQueryKey, view);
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

  it("heroRarityComparesWithTheRankYouWouldFallTo", () => {
    const years = (bar: number) => ({
      kind: "target",
      current: "600000",
      target: String(bar * 100000),
    });
    const hero = renderHero(
      { held: "legend", changes: [] },
      {
        ...fullPeers(),
        rankShares: {
          group: couples,
          shares: [
            { rank: "master", share: "0.2" },
            { rank: "legend", share: "0.048" },
          ],
        },
      },
      {
        rank: "legend",
        atRisk: { rank: "legend", causeRank: "grandmaster", daysLeft: 20 },
        ladder: [
          {
            key: "master",
            name: "Master",
            params: { spendingMultiple: "3" },
            progress: years(3),
          },
          {
            key: "legend",
            name: "Legend",
            params: { spendingMultiple: "25" },
            progress: years(25),
          },
        ],
      },
    );
    expect(hero).toHaveTextContent("You hold Legend");
    expect(hero).toHaveTextContent(/About 1 in 5 .* hold Master or higher\./);
    expect(hero).not.toHaveTextContent("25 years");
  });

  it("heroReadsYourSavingsAmongThoseAtTheRankYouWouldFallTo", () => {
    const hero = renderHero(
      { held: "legend", changes: [] },
      fullPeers({
        rankShares: {
          group: couples,
          shares: [{ rank: "silver", share: "0.5" }],
          savings: [
            {
              rank: "silver",
              unit: "years",
              group: couples,
              steps: [{ value: 6, share: "0.02053" }],
            },
          ],
        },
      }),
      {
        rank: "legend",
        currency: "USD",
        atRisk: { rank: "legend", causeRank: "gold", daysLeft: 13 },
        ladder: [
          { key: "silver", name: "Silver" },
          { key: "gold", name: "Gold" },
          {
            key: "legend",
            name: "Legend",
            params: { spendingMultiple: "25" },
            progress: {
              kind: "target",
              current: "600000",
              target: "2500000",
              percent: 24,
            },
          },
        ],
      },
    );
    expect(hero).toHaveTextContent(
      /You've saved \$600,000, 6 years of your expenses\. About 1 in 49 couples 35–44 who hold Silver or lower have achieved this\./,
    );
  });

  it("heroHasNoRarityWhenYouWouldFallToIron", () => {
    const hero = renderHero({ held: "gold", changes: [] }, fullPeers(), {
      ...ranks,
      atRisk: { rank: "gold", causeRank: "bronze", daysLeft: 20 },
    });
    expect(hero).toHaveTextContent("You hold Gold");
    expect(hero).not.toHaveTextContent("About");
  });

  it("heroRarityNeedsAShare", () => {
    const withShare = renderHero({ held: "gold", changes: [] });
    // One sentence saying what holding Gold means (each household's own 3 months), so it never
    // reads as reaching your number; the title already names the rank.
    expect(withShare).toHaveTextContent(
      /About 1 in \d+ .* have saved 3 months of their expenses\./,
    );
    expect(withShare).not.toHaveTextContent(/Gold · /);
  });

  it("heroRarityNamesTheSharesOwnGroupAfterAFallback", () => {
    const hero = renderHero(
      { held: "gold", changes: [] },
      fullPeers({
        rankShares: {
          group: couples,
          shares: [
            {
              rank: "gold",
              share: "0.21000",
              group: { ...couples, householdType: "all", fellBack: true },
            },
          ],
        },
      }),
    );
    expect(hero).toHaveTextContent(
      "About 1 in 5 of all households 35–44 have saved 3 months of their expenses.",
    );
    expect(hero).not.toHaveTextContent("couples");
  });

  it("heroWithoutAShareStillShows", () => {
    const hero = renderHero(
      { held: "gold", changes: [] },
      fullPeers({ rankShares: undefined }),
    );
    expect(hero).toHaveTextContent("You hold Gold");
    expect(hero).not.toHaveTextContent(/About 1 in/);
  });
});
