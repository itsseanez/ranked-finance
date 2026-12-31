import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { render, screen, within } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import type { DrillTarget } from "@/features/reports/api";
import { TransactionSummary } from "@/features/reports/TransactionSummary";
import { CURRENT_MONTH } from "@/features/reports/period";
import type { ReportParams } from "@/features/reports/url-state";

const params: ReportParams = {
  period: CURRENT_MONTH,
  scope: "household",
  accountIds: [],
  categoryKeys: [],
  merchantKeys: [],
  tagIds: [],
  untagged: false,
};

function renderSummary(
  response: Record<string, unknown>,
  target: DrillTarget = { flow: "cash_flow" },
) {
  vi.stubGlobal(
    "fetch",
    vi.fn(async () => Response.json(response)),
  );
  return render(
    <QueryClientProvider
      client={
        new QueryClient({ defaultOptions: { queries: { retry: false } } })
      }
    >
      <TransactionSummary params={params} target={target} currency="USD" />
    </QueryClientProvider>,
  );
}

const valueFor = async (label: string) => {
  const term = await screen.findByText(label);
  return term.closest("div")?.querySelector("dd") ?? null;
};

afterEach(() => {
  vi.unstubAllGlobals();
});

describe("TransactionSummary", () => {
  it("showsTheFiveFigures", async () => {
    renderSummary({
      count: 4,
      largest: {
        id: "t1",
        merchant: "Acme Payroll",
        date: "2026-11-01",
        amount: "3000.00",
      },
      average: "900.00",
      income: "3000.00",
      spending: "100.01",
      invested: "0.00",
    });

    expect(await valueFor("Total transactions")).toHaveTextContent("4");
    const largestRow = (await screen.findByText("Largest transaction")).closest(
      "div",
    );
    expect(largestRow).toHaveTextContent("+$3,000.00");
    expect(largestRow).toHaveTextContent("Acme Payroll");
    expect(largestRow).toHaveTextContent("Nov 1, 2026");
    expect(await valueFor("Average transaction")).toHaveTextContent("$900.00");
    expect(await valueFor("Total income")).toHaveTextContent("$3,000.00");
    expect(await valueFor("Total spending")).toHaveTextContent("$100.01");
    expect(screen.queryByText("Total invested")).not.toBeInTheDocument();
  });

  it("showsDashesWhenThereAreNone", async () => {
    renderSummary({
      count: 0,
      largest: null,
      average: null,
      income: "0.00",
      spending: "0.00",
      invested: "0.00",
    });

    for (const label of [
      "Total transactions",
      "Largest transaction",
      "Average transaction",
      "Total income",
      "Total spending",
    ]) {
      expect(await valueFor(label)).toHaveTextContent("–");
    }
    expect(screen.queryByText("Total invested")).not.toBeInTheDocument();
  });

  it("showsInvestedOnlyWhenThereIsSome", async () => {
    renderSummary({
      count: 2,
      largest: {
        id: "t1",
        merchant: "Vanguard",
        date: "2026-11-04",
        amount: "-500.00",
      },
      average: "275.00",
      income: "0.00",
      spending: "50.00",
      invested: "500.00",
    });

    expect(await valueFor("Total invested")).toHaveTextContent("$500.00");
    const summary = screen.getByRole("region", { name: "Summary" });
    expect(within(summary).getByText("Total invested")).toBeInTheDocument();
  });

  it("incomeOmitsTotalSpending", async () => {
    const { unmount } = renderSummary(
      {
        count: 1,
        largest: {
          id: "t1",
          merchant: "Acme Payroll",
          date: "2026-11-01",
          amount: "3000.00",
        },
        average: "3000.00",
        income: "3000.00",
        spending: "0.00",
        invested: "0.00",
      },
      { flow: "income" },
    );

    expect(await valueFor("Total income")).toHaveTextContent("$3,000.00");
    expect(screen.queryByText("Total spending")).not.toBeInTheDocument();
    unmount();

    renderSummary(
      {
        count: 0,
        largest: null,
        average: null,
        income: "0.00",
        spending: "0.00",
        invested: "0.00",
      },
      { flow: "income" },
    );

    expect(await valueFor("Total income")).toHaveTextContent("–");
    expect(screen.queryByText("Total spending")).not.toBeInTheDocument();
  });

  it("spendingOmitsTotalIncome", async () => {
    const { unmount } = renderSummary(
      {
        count: 1,
        largest: {
          id: "t1",
          merchant: "Grocer",
          date: "2026-11-02",
          amount: "-100.01",
        },
        average: "100.01",
        income: "0.00",
        spending: "100.01",
        invested: "0.00",
      },
      { flow: "spending" },
    );

    expect(await valueFor("Total spending")).toHaveTextContent("$100.01");
    expect(screen.queryByText("Total income")).not.toBeInTheDocument();
    unmount();

    renderSummary(
      {
        count: 0,
        largest: null,
        average: null,
        income: "0.00",
        spending: "0.00",
        invested: "0.00",
      },
      { flow: "spending" },
    );

    expect(await valueFor("Total spending")).toHaveTextContent("–");
    expect(screen.queryByText("Total income")).not.toBeInTheDocument();
  });

  it("investedOmitsIncomeAndSpending", async () => {
    const { unmount } = renderSummary(
      {
        count: 1,
        largest: {
          id: "t1",
          merchant: "Vanguard",
          date: "2026-11-04",
          amount: "-500.00",
        },
        average: "500.00",
        income: "0.00",
        spending: "0.00",
        invested: "500.00",
      },
      { flow: "invested" },
    );

    expect(await valueFor("Total invested")).toHaveTextContent("$500.00");
    expect(screen.queryByText("Total income")).not.toBeInTheDocument();
    expect(screen.queryByText("Total spending")).not.toBeInTheDocument();
    unmount();

    renderSummary(
      {
        count: 0,
        largest: null,
        average: null,
        income: "0.00",
        spending: "0.00",
        invested: "0.00",
      },
      { flow: "invested" },
    );

    expect(await valueFor("Total invested")).toHaveTextContent("–");
    expect(screen.queryByText("Total income")).not.toBeInTheDocument();
    expect(screen.queryByText("Total spending")).not.toBeInTheDocument();
  });
});
