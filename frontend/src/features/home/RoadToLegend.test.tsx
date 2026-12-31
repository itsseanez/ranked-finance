import { render, screen, within } from "@testing-library/react";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { MemoryRouter } from "react-router";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { RoadToLegend } from "@/features/home/RoadToLegend";
import type { PlanView } from "@/lib/plan";
import { planQueryKey } from "@/lib/query-keys";
import type { RankView, RanksView } from "@/lib/ranks";

// Today is Dec 11, 2026 in the owner's zone; Jan 20 is 40 days out, June 2027 beyond 90.
const NOW = new Date("2026-12-11T17:00:00Z");

const keys = [
  "iron",
  "bronze",
  "silver",
  "gold",
  "platinum",
  "diamond",
  "master",
  "grandmaster",
  "legend",
];

/** The nine ranks, reached up to `held`, with `changes` laid over individual ranks. */
function ladder(
  held: string,
  changes: Record<string, Partial<RankView>> = {},
): RankView[] {
  const at = keys.indexOf(held);
  return keys.map((key, i) => ({
    key,
    name: key[0].toUpperCase() + key.slice(1),
    state:
      i <= at
        ? "reached"
        : i === at + 1
          ? "in_progress"
          : i === at + 2
            ? "next"
            : "locked",
    params:
      key === "legend"
        ? { spendingMultiple: "25" }
        : key === "diamond"
          ? { spendingMultiple: "1", target: "36000.00" }
          : {},
    projection: i <= at ? "reached" : "unknown",
    ...changes[key],
  }));
}

function renderBand(view: RanksView, plan?: PlanView) {
  const client = new QueryClient({
    defaultOptions: { queries: { retry: false, staleTime: Infinity } },
  });
  // The owner's zone and optional plan, so the band never asks the server.
  client.setQueryData(["me"], { timeZone: "America/New_York" });
  if (plan) client.setQueryData(planQueryKey, plan);
  return render(
    <QueryClientProvider client={client}>
      <MemoryRouter>
        <RoadToLegend view={view} />
      </MemoryRouter>
    </QueryClientProvider>,
  );
}

/** Finds an element whose full text (across `<Figures />` `<strong>` splits) matches `pattern`. */
function byFullText(tag: string, pattern: RegExp) {
  return screen.getByText(
    (_, element) =>
      element?.tagName === tag && pattern.test(element.textContent ?? ""),
  );
}

beforeEach(() => {
  vi.useFakeTimers({ toFake: ["Date"] });
  vi.setSystemTime(NOW);
});

afterEach(() => {
  vi.useRealTimers();
});

describe("RoadToLegend", () => {
  // The band leads with the fix to keep the rank; a date to reach it would contradict that.
  it("anAtRiskRankShowsNoPace", () => {
    renderBand({
      rank: "gold",
      currency: "USD",
      atRisk: {
        rank: "gold",
        causeRank: "gold",
        daysLeft: 5,
        shortfall: {
          kind: "target",
          current: "8000.00",
          target: "9000.00",
          percent: 88,
        },
      },
      ladder: ladder("gold", {
        gold: {
          progress: {
            kind: "target",
            current: "8000.00",
            target: "9000.00",
            percent: 88,
          },
          projection: "projected",
          projectedOn: "2027-01-20",
        },
      }),
    });

    expect(screen.queryByText(/on current pace/i)).toBeNull();
    expect(screen.queryByText(/around/i)).toBeNull();
  });

  // Platinum is debt only: its debt line, then the date on its own row, like Silver.
  it("platinumInProgressShowsTheDebtLeftAndTheDate", () => {
    renderBand({
      rank: "gold",
      currency: "USD",
      ladder: ladder("gold", {
        platinum: {
          progress: { kind: "remaining", count: 1, amount: "2000.00" },
          projection: "projected",
          projectedOn: "2027-01-20",
        },
      }),
    });

    expect(
      byFullText("SPAN", /^1 debt not yet covered · \$2,000 left$/),
    ).toBeInTheDocument();
    expect(
      byFullText("P", /^Around Jan 20 on current pace$/),
    ).toBeInTheDocument();
    expect(screen.queryByText(/saved/i)).toBeNull();
  });

  it("diamondInProgressNamesTheGrowthItAssumes", () => {
    renderBand({
      rank: "platinum",
      currency: "USD",
      growth: "0.07",
      ladder: ladder("platinum", {
        diamond: {
          progress: {
            kind: "target",
            current: "12000.00",
            target: "36000.00",
            percent: 33,
          },
          projection: "projected",
          projectedOn: "2027-06-11",
        },
      }),
    });

    expect(
      byFullText("P", /^Around June, 2027 on current pace$/),
    ).toBeInTheDocument();
    expect(
      screen.getByText("Assumes 7% a year investment return, after inflation"),
    ).toBeInTheDocument();
  });

  it("noPaceSaysSo", () => {
    renderBand({
      rank: "silver",
      currency: "USD",
      ladder: ladder("silver", {
        gold: {
          progress: {
            kind: "target",
            current: "3000.00",
            target: "9000.00",
            percent: 33,
          },
          projection: "no_pace",
        },
      }),
    });

    expect(screen.getByText(/Not at your current pace/)).toBeInTheDocument();
  });

  // A non-amount action fix must not show an unrelated progress bar from the held rank.
  it("nonAmountAtRiskReasonHidesUnrelatedRankBar", () => {
    renderBand({
      rank: "gold",
      currency: "USD",
      atRisk: {
        rank: "gold",
        causeRank: "silver",
        reason: "enter_apr",
        daysLeft: 9,
        shortfall: { kind: "remaining", count: 1, amount: "2000.00" },
      },
      ladder: ladder("gold", {
        gold: {
          progress: {
            kind: "target",
            current: "8000.00",
            target: "9000.00",
            percent: 88,
          },
        },
      }),
    });

    expect(
      screen.getByText(
        "Enter the APR on your debt within 9 days to keep Gold.",
      ),
    ).toBeInTheDocument();
    expect(screen.queryByRole("progressbar")).toBeNull();
    expect(screen.queryByText(/\$8,000/)).toBeNull();
    expect(screen.queryByText(/\$9,000/)).toBeNull();
  });

  it("multiNeedAtRiskListsEachNeedWithFirstBadgeAndRecoveryStep", () => {
    renderBand(
      {
        rank: "legend",
        currency: "USD",
        atRisk: {
          rank: "legend",
          causeRank: "gold",
          daysLeft: 13,
          shortfall: {
            kind: "target",
            current: "1000.00",
            target: "26703.24",
            percent: 4,
          },
        },
        ladder: ladder("legend", {
          gold: {
            params: { spendingMonths: "3" },
            progress: {
              kind: "target",
              current: "1000.00",
              target: "26703.24",
              percent: 4,
            },
          },
          platinum: {
            progress: { kind: "remaining", count: 2, amount: "5000.00" },
          },
          legend: {
            params: { spendingMultiple: "25" },
            progress: {
              kind: "target",
              current: "600000.00",
              target: "2500000.00",
              percent: 24,
            },
          },
        }),
      },
      {
        route: [
          {
            kind: "rank",
            rank: "gold",
            recovery: true,
            steps: [{ number: 1, kind: "rank" }],
          },
        ],
      },
    );

    const lists = screen.getAllByRole("list");
    const needsList = lists[1];
    const items = within(needsList).getAllByRole("listitem");
    expect(items).toHaveLength(3);
    expect(within(items[0]).getByText("Emergency fund")).toBeInTheDocument();
    expect(within(items[0]).getByText("First")).toBeInTheDocument();
    expect(within(items[0]).getByText("4%")).toBeInTheDocument();
    expect(within(items[1]).getByText("Debt")).toBeInTheDocument();
    expect(within(items[1]).queryByText("First")).toBeNull();
    expect(within(items[2]).getByText("Total savings")).toBeInTheDocument();
    expect(within(items[2]).getByText("24%")).toBeInTheDocument();

    expect(
      screen.getByRole("link", { name: "Step 1 of your plan" }),
    ).toHaveAttribute("href", "/plan#step-1");
  });

  it("topRankCelebratesWithFreedomAndSavedSummary", () => {
    renderBand({
      rank: "legend",
      currency: "USD",
      ladder: ladder("legend", {
        legend: {
          params: { spendingMultiple: "25" },
          progress: {
            kind: "target",
            current: "1412000.00",
            target: "1200000.00",
            percent: 100,
          },
        },
      }),
    });

    expect(screen.getByText("You hold the top rank.")).toBeInTheDocument();
    expect(
      screen.getByText(/You don't have to work anymore/),
    ).toBeInTheDocument();
    expect(
      byFullText(
        "P",
        /^You've saved \$1,412,000, 29 years of your expenses\.$/,
      ),
    ).toBeInTheDocument();
  });

  it("pausedCountdownShowsQuietlyOnlyWhenNotAtRisk", () => {
    const note =
      "Gold: met today. Keep it up 5 more days to clear the countdown (9 days left if it slips).";
    const { unmount } = renderBand({
      rank: "gold",
      currency: "USD",
      paused: { causeRank: "gold", clearIn: 5, daysLeft: 9 },
      ladder: ladder("gold"),
    });
    expect(screen.getByText(note)).toBeInTheDocument();

    unmount();
    renderBand({
      rank: "gold",
      currency: "USD",
      paused: { causeRank: "gold", clearIn: 5, daysLeft: 9 },
      atRisk: {
        rank: "gold",
        causeRank: "gold",
        daysLeft: 9,
        shortfall: {
          kind: "target",
          current: "8000.00",
          target: "9000.00",
          percent: 88,
        },
      },
      ladder: ladder("gold"),
    });
    expect(screen.queryByText(note)).toBeNull();
  });
});
