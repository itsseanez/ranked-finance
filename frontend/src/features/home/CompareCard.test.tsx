import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { render, screen, waitFor } from "@testing-library/react";
import { MemoryRouter } from "react-router";
import { afterEach, describe, expect, it, vi } from "vitest";
import { CompareCard } from "@/features/home/CompareCard";
import { peersQueryKey } from "@/lib/query-keys";
import { wholeText } from "@/test/whole-text";

const couples = {
  ageBand: "35_44",
  householdType: "couple",
  unit: "household",
};

const full = {
  usOnly: false,
  netWorth: {
    group: couples,
    percentile: 72,
    median: "0.00",
    low: "-2000.00",
    high: "900000.00",
    mine: "250000.00",
    currency: "USD",
    source: "SCF",
  },
  spending: {
    group: couples,
    monthsUsed: 12,
    comparedMine: "3410.00",
    comparedAverage: "3900.00",
    source: "CE",
  },
  debts: {
    group: couples,
    total: "12000.00",
    totalStanding: {
      kind: "less",
      percent: 80,
      median: "40000.00",
      low: "0.00",
      high: "180000.00",
    },
  },
};

function renderCard(peers: unknown) {
  vi.stubGlobal(
    "fetch",
    vi.fn(async () => Response.json(peers)),
  );
  render(
    <QueryClientProvider client={new QueryClient()}>
      <MemoryRouter>
        <CompareCard />
      </MemoryRouter>
    </QueryClientProvider>,
  );
}

afterEach(() => vi.unstubAllGlobals());

describe("CompareCard", () => {
  it("threeLinesWhenPresent", async () => {
    renderCard(full);
    expect(
      await screen.findByText(
        wholeText(/higher than about 72% of couples 35–44/i),
      ),
    ).toBeTruthy();
    expect(
      screen.getByText(wholeText("$3,410/mo · average $3,900/mo")),
    ).toBeTruthy();
    expect(
      screen.getByText(wholeText("Less debt than about 80% of couples 35–44")),
    ).toBeTruthy();
  });

  it("eachLineHasAStrip", async () => {
    renderCard(full);
    const card = await screen.findByRole("region", {
      name: "How you compare",
    });
    await waitFor(() =>
      expect(card).toHaveTextContent(
        "You're at $250,000. The median is $0, the 10th percentile is -$2,000 and the 90th is $900,000.",
      ),
    );
    expect(card).toHaveTextContent("You're at $3,410. The average is $3,900.");
    expect(card).toHaveTextContent(
      "You're at $12,000. The median is $40,000, the 10th percentile is $0 and the 90th is $180,000.",
    );
  });

  it("debtWithNoTotalReadsAsZero", async () => {
    const { total: _total, ...debts } = full.debts;
    renderCard({ ...full, debts });
    const card = await screen.findByRole("region", {
      name: "How you compare",
    });
    await waitFor(() =>
      expect(card).toHaveTextContent(
        "You're at $0. The median is $40,000, the 10th percentile is $0 and the 90th is $180,000.",
      ),
    );
  });

  it("missingLineOmitted", async () => {
    renderCard({ ...full, spending: undefined, debts: undefined });
    await screen.findByText(wholeText(/higher than about 72%/i));
    expect(screen.queryByText(/average/i)).toBeNull();
    expect(screen.queryByText(/debt/i)).toBeNull();
  });

  it("canadaOneLine", async () => {
    renderCard({ usOnly: true });
    expect(
      await screen.findByText(/cover the U\.S\. only for now/),
    ).toBeTruthy();
    expect(screen.queryByRole("link")).toBeNull();
  });

  // A U.S. household with nothing to compare yet gets no card, never the Canada line.
  it("nothingToShowRendersNothing", async () => {
    const fetch = vi.fn(async () => Response.json({ usOnly: false }));
    vi.stubGlobal("fetch", fetch);
    const client = new QueryClient();
    const { container } = render(
      <QueryClientProvider client={client}>
        <MemoryRouter>
          <CompareCard />
        </MemoryRouter>
      </QueryClientProvider>,
    );
    await waitFor(() =>
      expect(client.getQueryData(peersQueryKey)).toBeDefined(),
    );
    expect(screen.queryByText(/U\.S\. only/)).toBeNull();
    expect(container.innerHTML).toBe("");
  });

  it("noReferencePersonNamesAllHouseholds", async () => {
    const all = { ageBand: "all", householdType: "all", unit: "household" };
    renderCard({
      ...full,
      netWorth: { ...full.netWorth, group: all },
      spending: { ...full.spending, group: all },
      debts: { ...full.debts, group: all },
    });
    expect(
      await screen.findByText("Compared with all U.S. households"),
    ).toBeTruthy();
  });

  it("linkGoesToScorecard", async () => {
    renderCard(full);
    const link = await screen.findByRole("link", {
      name: /see how you compare/i,
    });
    expect(link.getAttribute("href")).toBe(
      "/reports?tab=compare#report-section-compare",
    );
  });

  it("missingPercentileOmitsTheNetWorthLine", async () => {
    renderCard({ ...full, netWorth: { group: couples, currency: "USD" } });
    await screen.findByText(wholeText("$3,410/mo · average $3,900/mo"));
    expect(screen.queryByText(/higher than|lower than/i)).toBeNull();
  });

  it("groupLineOnlyWhenAllLinesShareTheGroup", async () => {
    const all = { ageBand: "all", householdType: "all", unit: "household" };
    renderCard({ ...full, debts: { ...full.debts, group: all } });
    await screen.findByText(wholeText("$3,410/mo · average $3,900/mo"));
    expect(screen.queryByText(/^Compared with /)).toBeNull();
  });
});

describe("CompareCard curves", () => {
  const curved = {
    ...full,
    netWorth: {
      ...full.netWorth,
      // 99 cut points, p1 first: below zero at the bottom, a long right tail.
      cuts: Array.from({ length: 99 }, (_, i) =>
        (i < 50 ? -2000 + 40 * i : (i - 49) ** 2 * 400).toFixed(2),
      ),
    },
  };

  it("curveRowsDrawTheCurve", async () => {
    renderCard(curved);
    const card = await screen.findByRole("region", { name: "How you compare" });
    await waitFor(() =>
      expect(card).toHaveTextContent(
        "You're at $250,000. The median is $0, the 10th percentile is -$2,000 and the 90th is $900,000.",
      ),
    );
    expect(card.querySelector("[data-peer-curve]")).not.toBeNull();
  });

  it("noCutsDrawNoCurve", async () => {
    renderCard(full);
    const card = await screen.findByRole("region", { name: "How you compare" });
    await waitFor(() =>
      expect(card).toHaveTextContent(
        "You're at $250,000. The median is $0, the 10th percentile is -$2,000 and the 90th is $900,000.",
      ),
    );
    expect(card.querySelector("[data-peer-curve]")).toBeNull();
  });
});
