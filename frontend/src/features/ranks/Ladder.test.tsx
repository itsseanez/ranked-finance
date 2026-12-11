import { render, screen } from "@testing-library/react";
import { MemoryRouter } from "react-router";
import { describe, expect, it } from "vitest";
import { Ladder } from "@/features/ranks/Ladder";
import type { RankView, RanksView } from "@/lib/ranks";

const reached = (key: string, name: string): RankView => ({
  key,
  name,
  state: "reached",
});
const locked = (key: string, name: string): RankView => ({
  key,
  name,
  state: "locked",
  params: { netWorth: "100000.00" },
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

describe("Ladder", () => {
  it("showsTheRentalLoanHint", () => {
    const view: RanksView = {
      ...heldSilver,
      ladder: (heldSilver.ladder ?? []).map((rank) =>
        rank.key === "legend" ? { ...rank, hint: "link_rental_loan" } : rank,
      ),
    };
    render(
      <MemoryRouter>
        <Ladder view={view} />
      </MemoryRouter>,
    );
    expect(
      screen.getByText(
        "If your rental has a mortgage, link it to the property so Legend counts only your equity.",
      ),
    ).toBeInTheDocument();
  });

  it("showsNoHintWithoutOne", () => {
    render(
      <MemoryRouter>
        <Ladder view={heldSilver} />
      </MemoryRouter>,
    );
    expect(screen.queryByText(/link it to the property/)).toBeNull();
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
    render(
      <MemoryRouter>
        <Ladder view={view} />
      </MemoryRouter>,
    );
    expect(screen.getByText(/9 days to recover/)).toBeInTheDocument();
  });

  it("showsEachStateInWords", () => {
    render(<Ladder view={heldSilver} />);
    expect(screen.getAllByText("Reached")).toHaveLength(3);
    expect(screen.getByText("82%")).toBeInTheDocument();
    expect(screen.getAllByText("Next")).toHaveLength(1);
    expect(screen.getAllByText("Locked")).toHaveLength(4);
    expect(screen.getByText("You are here")).toBeInTheDocument();
  });

  it("listsLegendFirst", () => {
    render(<Ladder view={heldSilver} />);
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
        ...(heldSilver.ladder ?? []).slice(0, 5),
        reached("diamond", "Diamond"),
        ...(heldSilver.ladder ?? []).slice(6),
      ],
    };
    const { container } = render(<Ladder view={view} />);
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
    render(<Ladder view={view} />);
    expect(
      screen.getByText(/\$400 more in your emergency fund keeps Silver/),
    ).toBeInTheDocument();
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
    const { container } = render(
      <MemoryRouter>
        <Ladder view={view} />
      </MemoryRouter>,
    );
    expect(
      screen.getByText("Reconnect Chase within 9 days to keep Silver."),
    ).toBeInTheDocument();
    expect(
      screen.getByRole("link", { name: "Reconnect Chase" }),
    ).toHaveAttribute("href", "/accounts#connection-c1");
    expect(container.textContent).not.toMatch(/Day \d+ of \d+/);
  });
});
