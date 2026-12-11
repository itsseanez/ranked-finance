import { render, screen } from "@testing-library/react";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { MemoryRouter } from "react-router";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { RoadToLegend } from "@/features/home/RoadToLegend";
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
        ? { spendingMultiple: "25", annualGrowth: "0.05" }
        : key === "diamond"
          ? { spendingMultiple: "1", target: "36000.00" }
          : {},
    projection: i <= at ? "reached" : "unknown",
    ...changes[key],
  }));
}

function renderBand(view: RanksView) {
  const client = new QueryClient({
    defaultOptions: { queries: { retry: false, staleTime: Infinity } },
  });
  // The owner's zone, so the band never asks the server.
  client.setQueryData(["me"], { timeZone: "America/New_York" });
  return render(
    <QueryClientProvider client={client}>
      <MemoryRouter>
        <RoadToLegend view={view} />
      </MemoryRouter>
    </QueryClientProvider>,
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

  // Platinum shows its two parts, so there is no requirement line for the date to follow.
  it("platinumInProgressShowsTheDateAsASentence", () => {
    renderBand({
      rank: "gold",
      currency: "USD",
      ladder: ladder("gold", {
        platinum: {
          progress: {
            kind: "parts",
            debt: { kind: "remaining", count: 1, amount: "2000.00" },
            invested: {
              kind: "target",
              current: "100.00",
              target: "300.00",
              percent: 33,
            },
          },
          projection: "projected",
          projectedOn: "2027-01-20",
        },
      }),
    });

    expect(
      screen.getByText("Around Jan 20 on current pace"),
    ).toBeInTheDocument();
  });

  it("diamondInProgressNamesTheGrowthItAssumes", () => {
    renderBand({
      rank: "platinum",
      currency: "USD",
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
      screen.getByText(/around June, 2027 on current pace/),
    ).toHaveTextContent("assumes 5% a year investment return, after inflation");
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
});
