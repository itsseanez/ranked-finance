import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { MemoryRouter } from "react-router";
import { afterEach, describe, expect, it, vi } from "vitest";
import { Ladder } from "@/features/ranks/Ladder";
import type { RankView, RanksView } from "@/lib/ranks";
import { meQueryKey } from "@/lib/me";

const reached = (key: string, name: string): RankView => ({
  key,
  name,
  state: "reached",
});
const locked = (key: string, name: string): RankView => ({
  key,
  name,
  state: "locked",
  params: { spendingMultiple: "1", target: "24000.00" },
});

const gold: RankView = {
  key: "gold",
  name: "Gold",
  state: "in_progress",
  params: { spendingMonths: "3", target: "10000.00" },
  progress: {
    kind: "target",
    current: "8200.00",
    target: "10000.00",
    percent: 82,
  },
};

const heldSilver: RanksView = {
  rank: "silver",
  currency: "USD",
  ladder: [
    reached("iron", "Iron"),
    reached("bronze", "Bronze"),
    reached("silver", "Silver"),
    gold,
    {
      key: "platinum",
      name: "Platinum",
      state: "next",
      progress: { kind: "none" },
    },
    locked("diamond", "Diamond"),
    locked("master", "Master"),
    locked("grandmaster", "Grandmaster"),
    locked("legend", "Legend"),
  ],
  history: [],
};

const withLegendHint = (hint: string, hintAccountId: string): RanksView => ({
  ...heldSilver,
  ladder: (heldSilver.ladder ?? []).map((rank) =>
    rank.key === "legend" ? { ...rank, hint, hintAccountId } : rank,
  ),
});

/** A member's view; the role is seeded and the lookups never refetched, so the fetch stubs stay simple. */
function memberClient() {
  const client = new QueryClient({
    defaultOptions: { queries: { staleTime: Infinity } },
  });
  client.setQueryData(meQueryKey, { id: "u1", role: "member" });
  return client;
}

const renderLadder = (view: RanksView) =>
  render(
    <QueryClientProvider client={memberClient()}>
      <MemoryRouter>
        <Ladder view={view} />
      </MemoryRouter>
    </QueryClientProvider>,
  );

const chooseText =
  "Which property do you live in? Your rank leaves your home out and counts the equity in your other property.";
const loanText =
  "A mortgage isn't linked to a property. Link each mortgage to its property so your rank counts only your equity.";

afterEach(() => vi.unstubAllGlobals());

describe("Ladder", () => {
  it("showsAProjectionOnlyForUnreachedRanks", () => {
    const view: RanksView = {
      ...heldSilver,
      ladder: (heldSilver.ladder ?? []).map((rank) =>
        rank.key === "silver"
          ? { ...rank, projection: "reached" }
          : rank.key === "gold"
            ? { ...rank, projection: "no_pace" }
            : rank,
      ),
    };
    renderLadder(view);
    expect(screen.getAllByText("Not at your current pace")).toHaveLength(1);
  });

  it("showsTheRentalLoanHint", () => {
    renderLadder(withLegendHint("link_rental_loan", "r1"));
    expect(screen.getByText(loanText)).toBeInTheDocument();
  });

  it("rentalLoanHintLinksToTheRental", () => {
    renderLadder(withLegendHint("link_rental_loan", "r1"));
    expect(screen.getByRole("link", { name: "Link a loan" })).toHaveAttribute(
      "href",
      "/accounts/r1",
    );
    expect(
      screen.queryByRole("button", { name: "I don't own my home" }),
    ).toBeNull();
  });

  it("chooseResidenceHintLinksToTheProperty", () => {
    renderLadder(withLegendHint("choose_primary_residence", "p1"));
    expect(screen.getByText(chooseText)).toBeInTheDocument();
    expect(
      screen.getByRole("link", { name: "Choose your home" }),
    ).toHaveAttribute("href", "/accounts/p1");
  });

  it("iDontOwnMyHomeSendsTheAnswer", async () => {
    const fetchMock = vi.fn<typeof fetch>(
      async () => new Response(null, { status: 204 }),
    );
    vi.stubGlobal("fetch", fetchMock);
    renderLadder(withLegendHint("choose_primary_residence", "p1"));
    await userEvent.click(
      screen.getByRole("button", { name: "I don't own my home" }),
    );
    await waitFor(() => {
      const put = fetchMock.mock.calls.find(
        ([, init]) => (init as RequestInit | undefined)?.method === "PUT",
      );
      expect(put?.[0]).toBe("/api/v1/accounts/residence");
      expect(put?.[1]).toMatchObject({ body: '{"ownsNoHome":true}' });
    });
  });

  it("iDontOwnMyHomeShowsAFailure", async () => {
    vi.stubGlobal(
      "fetch",
      vi.fn(async () => new Response(null, { status: 500 })),
    );
    renderLadder(withLegendHint("choose_primary_residence", "p1"));
    await userEvent.click(
      screen.getByRole("button", { name: "I don't own my home" }),
    );
    expect(await screen.findByRole("alert")).toBeInTheDocument();
  });

  it("showsNoHintWithoutOne", () => {
    renderLadder(heldSilver);
    expect(screen.queryByText(/link each mortgage/i)).toBeNull();
  });

  it("atRiskKeepsTheDeadlineForAReasonWithoutDays", () => {
    const view: RanksView = {
      ...heldSilver,
      atRisk: {
        rank: "silver",
        daysLeft: 9,
        causeRank: "bronze",
        reason: "choose_emergency_fund",
      },
    };
    renderLadder(view);
    expect(screen.getByText(/9 days to recover/)).toBeInTheDocument();
  });

  it("showsEachStateInWords", () => {
    renderLadder(heldSilver);
    expect(screen.getAllByText("Reached")).toHaveLength(3);
    expect(screen.getByText("82%")).toBeInTheDocument();
    expect(screen.getAllByText("Next")).toHaveLength(1);
    expect(screen.getAllByText("Locked")).toHaveLength(4);
    // Locked shows as a lock icon; the word stays for screen readers.
    for (const word of screen.getAllByText("Locked")) {
      expect(word).toHaveClass("sr-only");
    }
    expect(screen.getByText("You are here")).toBeInTheDocument();
  });

  it("listsLegendFirst", () => {
    renderLadder(heldSilver);
    const names = screen.getAllByRole("heading", { level: 3 });
    expect(names[0]).toHaveTextContent("Legend");
    expect(names[8]).toHaveTextContent("Iron");
  });

  it("atRiskLeadsWithTheFix", () => {
    const view: RanksView = {
      ...heldSilver,
      rank: "diamond",
      atRisk: {
        rank: "diamond",
        daysLeft: 11,
        causeRank: "diamond",
        shortfall: {
          kind: "target",
          current: "99600.00",
          target: "100000.00",
          percent: 99,
        },
      },
      ladder: [
        // Gold's fund is full, so Diamond's own amount is all that's short.
        ...(heldSilver.ladder ?? []).slice(0, 5).map((rank) =>
          rank.key === "gold"
            ? {
                ...rank,
                progress: {
                  kind: "target",
                  current: "10000.00",
                  target: "10000.00",
                  percent: 100,
                },
              }
            : rank,
        ),
        reached("diamond", "Diamond"),
        ...(heldSilver.ladder ?? []).slice(6),
      ],
    };
    const { container } = renderLadder(view);
    expect(screen.getByText(/\$400 more keeps Diamond/)).toBeInTheDocument();
    expect(screen.getByText(/11 days to recover/)).toBeInTheDocument();
    expect(container.textContent).not.toMatch(/lost|failed|unrealistic/i);
  });

  it("atRiskNamesTheLowerRankToFix", () => {
    const view: RanksView = {
      ...heldSilver,
      atRisk: {
        rank: "silver",
        daysLeft: 9,
        causeRank: "bronze",
        shortfall: {
          kind: "target",
          current: "600.00",
          target: "1000.00",
          percent: 60,
        },
      },
    };
    renderLadder(view);
    expect(
      screen.getByText(/\$400 more in your emergency fund keeps Silver/),
    ).toBeInTheDocument();
  });

  // Neither promise is true right now: Legend is slipping because Gold's rule isn't met.
  it("atRiskDropsWhatTheRankAndItsCauseFreeYouToDo", () => {
    const legendText = /You don't have to work anymore/;
    const goldText = /Lose your job and you have 3 months/;
    const silverText = /No more high interest/;
    const { unmount } = renderLadder(heldSilver);
    for (const line of [legendText, goldText, silverText])
      expect(screen.getByText(line)).toBeInTheDocument();
    unmount();

    renderLadder({
      ...heldSilver,
      rank: "legend",
      atRisk: { rank: "legend", daysLeft: 20, causeRank: "gold" },
    });
    expect(screen.queryByText(legendText)).toBeNull();
    expect(screen.queryByText(goldText)).toBeNull();
    expect(screen.getByText(silverText)).toBeInTheDocument();
  });

  // Ranks stack: with Gold's fund short, everything from Gold up goes and Silver stays.
  it("everyRankYouWouldLoseReadsAtRiskNotReached", () => {
    renderLadder({
      ...heldSilver,
      rank: "legend",
      atRisk: { rank: "legend", daysLeft: 13, causeRank: "gold" },
      ladder: (heldSilver.ladder ?? []).map((rank) => ({
        ...rank,
        state: "reached",
      })),
    });
    const row = (name: string) =>
      screen.getByRole("heading", { name, level: 3 }).closest("li")!;
    for (const name of [
      "Gold",
      "Platinum",
      "Diamond",
      "Master",
      "Grandmaster",
      "Legend",
    ]) {
      expect(row(name)).toHaveTextContent("At risk");
      expect(row(name)).not.toHaveTextContent("Reached");
      // What it frees you to do isn't safe to promise either.
      expect(row(name)).not.toHaveTextContent(/saved\. Work|runway|of freedom/);
    }
    for (const name of ["Silver", "Bronze", "Iron"]) {
      expect(row(name)).toHaveTextContent("Reached");
      expect(row(name)).not.toHaveTextContent("At risk");
    }
  });

  // A held rank that slipped shows its way back; one only held up by it has nothing of its own to do.
  it("aSlippedRankTracksWhatItTakesToGetItBack", () => {
    renderLadder({
      ...heldSilver,
      rank: "platinum",
      atRisk: {
        rank: "platinum",
        daysLeft: 13,
        causeRank: "gold",
        shortfall: { kind: "target", current: "1000.00", target: "26703.24" },
      },
      ladder: (heldSilver.ladder ?? []).map((rank) => {
        if (rank.key === "gold")
          return {
            ...rank,
            state: "reached",
            progress: {
              kind: "target",
              current: "1000.00",
              target: "26703.24",
              percent: 3,
            },
            projection: "projected",
            projectedOn: "2099-01-10",
          };
        return rank.key === "platinum" ? { ...rank, state: "reached" } : rank;
      }),
    });
    const row = (name: string) =>
      screen.getByRole("heading", { name, level: 3 }).closest("li")!;
    expect(row("Gold")).toHaveTextContent("At risk · 3%");
    expect(
      screen.getByRole("progressbar", { name: "Progress toward Gold" }),
    ).toHaveAttribute("value", "3");
    expect(row("Gold")).toHaveTextContent(
      "$1,000 of $26,703.24 in your emergency fund · $25,703.24 to go",
    );
    expect(row("Gold")).toHaveTextContent(
      "Around January, 2099 on current pace",
    );
    expect(row("Platinum")).toHaveTextContent("At risk");
    expect(row("Platinum")).not.toHaveTextContent("to go");
  });

  // Its own number is still met, so it reads like any rank waiting on a lower one.
  it("aHeldRankMetOnItsOwnShowsTheOpenLockWhileAtRisk", () => {
    renderLadder({
      ...heldSilver,
      rank: "diamond",
      atRisk: { rank: "diamond", daysLeft: 13, causeRank: "gold" },
      ladder: (heldSilver.ladder ?? []).map((rank) =>
        ["gold", "platinum", "diamond"].includes(rank.key ?? "")
          ? {
              ...rank,
              state: "reached",
              ...(rank.key !== "gold" && { unlocksWith: "gold" }),
            }
          : rank,
      ),
    });
    const row = (name: string) =>
      screen.getByRole("heading", { name, level: 3 }).closest("li")!;
    for (const name of ["Platinum", "Diamond"]) {
      expect(row(name)).toHaveTextContent("Unlocks with Gold");
      expect(row(name)).not.toHaveTextContent("At risk");
    }
    expect(row("Gold")).toHaveTextContent("At risk · 82%");
  });

  it("atRiskShowsTheReconnectFixWithALink", () => {
    const view: RanksView = {
      ...heldSilver,
      atRisk: {
        rank: "silver",
        daysLeft: 9,
        causeRank: "silver",
        reason: "reconnect_account",
        accounts: [
          {
            id: "abc",
            name: "Checking",
            institutionName: "Chase",
            connectionId: "c1",
          },
        ],
      },
    };
    const { container } = renderLadder(view);
    expect(
      screen.getByText("Reconnect Chase within 9 days to keep Silver."),
    ).toBeInTheDocument();
    expect(
      screen.getByRole("link", { name: "Reconnect Chase" }),
    ).toHaveAttribute("href", "/settings/institutions#connection-c1");
    expect(container.textContent).not.toMatch(/Day \d+ of \d+/);
  });
});

describe("Ladder waiting ranks", () => {
  it("aMetRankWaitingOnALowerOneSaysWhatUnlocksIt", () => {
    // Platinum's and Diamond's own numbers are met, but Gold isn't yet, so neither is held.
    const view: RanksView = {
      ...heldSilver,
      ladder: (heldSilver.ladder ?? []).map((rank) =>
        rank.key === "platinum" || rank.key === "diamond"
          ? { ...rank, state: "locked", unlocksWith: "gold" }
          : rank,
      ),
    };
    renderLadder(view);
    const row = (name: string) =>
      screen
        .getAllByRole("listitem")
        .find((li) => li.textContent?.startsWith(name))!;
    for (const name of ["Platinum", "Diamond"]) {
      expect(row(name)).toHaveTextContent("Unlocks with Gold");
      expect(row(name)).not.toHaveTextContent("Locked");
      // Said once, as the row's state, not again as a grey line under it.
      expect(row(name).textContent?.match(/Unlocks with Gold/g)).toHaveLength(
        1,
      );
    }
    // A rank that isn't met yet keeps its lock.
    expect(row("Master")).toHaveTextContent("Locked");
  });
});

describe("Ladder peer shares", () => {
  it("expenseBasedRanksSayTheyWereMeasuredOnEachHouseholdsOwnExpenses", () => {
    const couples = {
      ageBand: "35_44",
      householdType: "couple",
      unit: "household",
    };
    render(
      <QueryClientProvider client={memberClient()}>
        <MemoryRouter>
          <Ladder
            view={heldSilver}
            peers={{
              usOnly: false,
              rankShares: {
                group: couples,
                shares: [
                  { rank: "silver", share: "0.40" },
                  { rank: "gold", share: "0.21" },
                ],
              },
            }}
          />
        </MemoryRouter>
      </QueryClientProvider>,
    );
    const row = (name: string) =>
      screen
        .getAllByRole("listitem")
        .find((li) => li.textContent?.startsWith(name))!;
    // Gold scales with spending: each household was measured against its own expenses.
    // Short: the requirement is printed just above, so "this" points at it.
    expect(row("Gold")).toHaveTextContent(
      "21% of couples 35–44 have achieved this",
    );
    expect(row("Silver")).toHaveTextContent(
      "40% of couples 35–44 have achieved this",
    );
    // Each rung also says what that rank frees you to do.
    expect(row("Gold")).toHaveTextContent(
      "Lose your job and you have 3 months to land on your feet.",
    );
    expect(row("Silver")).toHaveTextContent(
      "No more high interest eating your paycheck.",
    );
  });

  it("aShareThatFellBackNamesItsOwnGroup", () => {
    render(
      <QueryClientProvider client={memberClient()}>
        <MemoryRouter>
          <Ladder
            view={heldSilver}
            peers={{
              usOnly: false,
              rankShares: {
                group: {
                  ageBand: "under_35",
                  householdType: "single_male",
                  unit: "household",
                },
                shares: [
                  {
                    rank: "gold",
                    share: "0.21",
                    group: {
                      ageBand: "under_35",
                      householdType: "all",
                      unit: "household",
                    },
                  },
                  { rank: "silver", share: "0.40" },
                ],
              },
            }}
          />
        </MemoryRouter>
      </QueryClientProvider>,
    );
    const row = (name: string) =>
      screen
        .getAllByRole("listitem")
        .find((li) => li.textContent?.startsWith(name))!;
    expect(row("Gold")).toHaveTextContent(
      "21% of all households under 35 have achieved this",
    );
    expect(row("Silver")).toHaveTextContent(
      "40% of single men under 35 have achieved this",
    );
  });
});
