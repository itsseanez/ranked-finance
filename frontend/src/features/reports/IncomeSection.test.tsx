import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { fireEvent, render, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { cloneElement, isValidElement, type ReactNode } from "react";
import { MemoryRouter } from "react-router";
import { describe, expect, it, vi } from "vitest";
import type { Report } from "@/features/reports/api";
import { IncomeSection } from "@/features/reports/IncomeSection";
import {
  incomeBucketDrill,
  incomeDrill,
  incomePayerDrill,
  type OnDrill,
} from "@/features/reports/drill";
import type { ReportParams } from "@/features/reports/url-state";

vi.mock("recharts", async () => {
  const actual = await vi.importActual<typeof import("recharts")>("recharts");
  return {
    ...actual,
    ResponsiveContainer: ({ children }: { children: ReactNode }) =>
      isValidElement<{ width?: number; height?: number }>(children)
        ? cloneElement(children, { width: 600, height: 300 })
        : null,
  };
});

const names: Record<string, string> = {
  "income.paycheck": "Paycheck",
  "income.interest": "Interest",
  "income.dividends": "Dividends",
  "income.tax_refund": "Tax refund",
  "income.other": "Other income",
};

const nameOf = (key: string | undefined) => (key ? (names[key] ?? key) : "");

const baseParams: ReportParams = {
  period: { kind: "period", unit: "quarter", at: "2026-Q4" },
  scope: "household",
  accountIds: [],
  categoryKeys: [],
  merchantKeys: [],
  tagIds: [],
  untagged: false,
};

const sampleReport = {
  currency: "USD",
  from: "2026-10-01",
  to: "2026-12-25",
  incomeSpending: { unit: "week", noIncome: false, buckets: [] },
  income: {
    total: "2745.00",
    unit: "week",
    byCategory: [
      { key: "income.paycheck", amount: "3000.00" },
      { key: "income.interest", amount: "45.00" },
      { key: "income.other", amount: "-300.00" },
    ],
    byPayer: [
      {
        merchantKey: "ACME",
        merchant: "Acme Payroll",
        amount: "3000.00",
        count: 2,
      },
      { merchantKey: null, merchant: null, amount: "45.00", count: 1 },
      {
        merchantKey: "CLAWBACK",
        merchant: "Clawback",
        amount: "-300.00",
        count: 1,
      },
    ],
    buckets: [
      {
        start: "2026-12-21",
        end: "2026-12-27",
        byCategory: {
          "income.paycheck": "3000.00",
          "income.interest": "45.00",
          "income.other": "-300.00",
        },
        byPayer: {
          ACME: "3000.00",
          "": "45.00",
          CLAWBACK: "-300.00",
        },
        total: "2745.00",
      },
      {
        start: "2026-12-28",
        end: "2026-12-31",
        byCategory: null,
        byPayer: null,
        total: null,
      },
    ],
  },
} as unknown as Report;

function renderIncome(
  report: Report = sampleReport,
  {
    initial = "/reports?tab=income",
    params = baseParams,
    onDrill = vi.fn(),
  }: {
    initial?: string;
    params?: ReportParams;
    onDrill?: OnDrill;
  } = {},
) {
  const result = render(
    <QueryClientProvider client={new QueryClient()}>
      <MemoryRouter initialEntries={[initial]}>
        <IncomeSection
          report={report}
          params={params}
          nameOf={nameOf}
          onDrill={onDrill}
        />
      </MemoryRouter>
    </QueryClientProvider>,
  );
  return { ...result, onDrill };
}

describe("IncomeSection", () => {
  it("barsViewStacksPositiveAndNegativeSeriesAndDrillsSegmentsAndLegend", async () => {
    const { container, onDrill } = renderIncome();

    // Three series: Paycheck, Interest, and reversed Other income.
    const series = container.querySelectorAll(".recharts-bar");
    expect(series).toHaveLength(3);
    // Future null bucket is not drawn.
    expect(series[0].querySelectorAll(".recharts-bar-rectangle")).toHaveLength(
      1,
    );
    expect(
      screen.getByText("Below zero: income that was reversed."),
    ).toBeInTheDocument();

    // Click the Interest bar segment (index 1).
    const interestBar = series[1].querySelector(".recharts-bar-rectangle")!;
    fireEvent.click(interestBar.querySelector("path, rect") ?? interestBar);
    expect(onDrill).toHaveBeenLastCalledWith(
      incomeBucketDrill(
        baseParams,
        { start: "2026-12-21", end: "2026-12-27" },
        "2026-12-25",
        { kind: "category", key: "income.interest" },
        { title: expect.stringContaining("Interest"), total: "$45" },
      ),
    );

    // Clicking a legend button drills the full period for that category.
    const legend = screen.getByRole("list", {
      name: /^Income categories in the chart/,
    });
    await userEvent.click(
      within(legend).getByRole("button", {
        name: "Show the transactions for Paycheck",
      }),
    );
    expect(onDrill).toHaveBeenLastCalledWith(
      incomeDrill(baseParams, "income.paycheck", {
        title: "Paycheck",
        total: "$3,000",
      }),
    );

    // Export CSV link points to income.csv.
    expect(
      screen.getByRole("link", { name: "Export Income as CSV" }),
    ).toHaveAttribute(
      "href",
      expect.stringContaining("/api/v1/reports/income.csv"),
    );
  });

  it("barsViewDrillsNoPayerAndOtherBucketSegments", async () => {
    const manyPayers = {
      ...sampleReport,
      income: {
        total: "800.00",
        unit: "month",
        byCategory: [],
        byPayer: [
          ...Array.from({ length: 7 }, (_, i) => ({
            merchantKey: `P${i + 1}`,
            merchant: `Payer ${i + 1}`,
            amount: "100.00",
            count: 1,
          })),
          { merchantKey: null, merchant: null, amount: "100.00", count: 1 },
        ],
        buckets: [
          {
            start: "2026-11-01",
            end: "2026-11-30",
            byCategory: {},
            byPayer: {
              P1: "100.00",
              P2: "100.00",
              P3: "100.00",
              P4: "100.00",
              P5: "100.00",
              P6: "100.00",
              P7: "100.00",
              "": "100.00",
            },
            total: "800.00",
          },
        ],
      },
    } as unknown as Report;
    const { container, onDrill } = renderIncome(manyPayers, {
      initial: "/reports?tab=income&incomeBy=payer",
    });

    // 6 individual payer series + Other = 7 stacked series.
    const series = container.querySelectorAll(".recharts-bar");
    expect(series).toHaveLength(7);

    // Clicking the last bar ("Other") drills the whole bucket.
    const otherBar = series[6].querySelector(".recharts-bar-rectangle")!;
    fireEvent.click(otherBar.querySelector("path, rect") ?? otherBar);
    expect(onDrill).toHaveBeenLastCalledWith(
      incomeBucketDrill(
        baseParams,
        { start: "2026-11-01", end: "2026-11-30" },
        "2026-12-25",
        { kind: "all" },
        { title: expect.stringContaining("Income"), total: "$800" },
      ),
    );

    // Switch to a bucket containing No payer at the top and click it.
    const noPayerOnly = {
      ...sampleReport,
      income: {
        total: "45.00",
        unit: "month",
        byCategory: [],
        byPayer: [
          { merchantKey: null, merchant: null, amount: "45.00", count: 1 },
        ],
        buckets: [
          {
            start: "2026-11-01",
            end: "2026-11-30",
            byCategory: {},
            byPayer: { "": "45.00" },
            total: "45.00",
          },
        ],
      },
    } as unknown as Report;
    const second = renderIncome(noPayerOnly, {
      initial: "/reports?tab=income&incomeBy=payer",
    });
    const noPayerBar = second.container.querySelector(
      ".recharts-bar .recharts-bar-rectangle",
    )!;
    fireEvent.click(noPayerBar.querySelector("path, rect") ?? noPayerBar);
    expect(second.onDrill).toHaveBeenLastCalledWith(
      incomeBucketDrill(
        baseParams,
        { start: "2026-11-01", end: "2026-11-30" },
        "2026-12-25",
        { kind: "payer", merchantKey: null },
        { title: expect.stringContaining("No payer"), total: "$45" },
      ),
    );
  });

  it("donutViewShowsNetTotalInCentreReversedLineInLegendAndNote", async () => {
    const { onDrill } = renderIncome(sampleReport, {
      initial: "/reports?tab=income&incomeView=donut",
    });

    const centre = document.querySelector("figure figcaption")!;
    expect(centre).toHaveTextContent("Net income");
    expect(centre).toHaveTextContent("$2,745");

    const list = screen.getByRole("list", {
      name: "Each income category's share of income",
    });
    expect(list).toHaveTextContent("Other income");
    expect(list).toHaveTextContent("(Reversed)");
    expect(list).toHaveTextContent("-$300");
    expect(
      screen.getByText(
        "One category had more reversed than came in, so it isn't a slice and the slices add up to more than net income in the middle. It's listed above with its amount.",
      ),
    ).toBeInTheDocument();

    // Clicking No payer in By payer mode sends noMerchant: true.
    await userEvent.click(screen.getByRole("radio", { name: "By payer" }));
    const payerList = screen.getByRole("list", {
      name: "Each payer's share of income",
    });
    expect(
      screen.getByText(
        "One payer had more reversed than came in, so it isn't a slice and the slices add up to more than net income in the middle. It's listed above with its amount.",
      ),
    ).toBeInTheDocument();
    await userEvent.click(
      within(payerList).getByRole("button", {
        name: "Show the transactions for No payer",
      }),
    );
    expect(onDrill).toHaveBeenLastCalledWith(
      incomePayerDrill(baseParams, "", { title: "No payer", total: "$45" }),
    );
    expect(onDrill).toHaveBeenLastCalledWith(
      expect.objectContaining({
        target: { flow: "income", noMerchant: true },
      }),
    );
  });

  it("donutViewShowsZeroNetLinesWithoutReversedLabelAndAllZeroMessage", async () => {
    const withZero = {
      ...sampleReport,
      income: {
        total: "3000.00",
        unit: "month",
        byCategory: [
          { key: "income.paycheck", amount: "3000.00" },
          { key: "income.other", amount: "0.00" },
        ],
        byPayer: [],
        buckets: [],
      },
    } as unknown as Report;
    const { onDrill, unmount } = renderIncome(withZero, {
      initial: "/reports?tab=income&incomeView=donut",
    });
    const list = screen.getByRole("list", {
      name: "Each income category's share of income",
    });
    expect(list).toHaveTextContent("Other income");
    expect(list).not.toHaveTextContent("(Reversed)");
    expect(
      screen.queryByText(/slices add up to more than net income/),
    ).not.toBeInTheDocument();
    await userEvent.click(
      within(list).getByRole("button", {
        name: "Show the transactions for Other income",
      }),
    );
    expect(onDrill).toHaveBeenLastCalledWith(
      incomeDrill(baseParams, "income.other", {
        title: "Other income",
        total: "$0",
      }),
    );
    unmount();

    const allZero = {
      ...sampleReport,
      income: {
        total: "0.00",
        unit: "month",
        byCategory: [{ key: "income.other", amount: "0.00" }],
        byPayer: [],
        buckets: [],
      },
    } as unknown as Report;
    renderIncome(allZero, {
      initial: "/reports?tab=income&incomeView=donut",
    });
    expect(
      screen.getByText(
        "Income in this period netted to zero, so there's nothing to draw. The list shows each amount.",
      ),
    ).toBeInTheDocument();
    expect(
      screen.queryByText(/More income was reversed/),
    ).not.toBeInTheDocument();
    expect(
      screen.getByRole("list", {
        name: "Each income category's share of income",
      }),
    ).toHaveTextContent("Other income");
  });

  it("donutViewHandlesAllReversedIncome", () => {
    const allReversed = {
      ...sampleReport,
      income: {
        total: "-150.00",
        unit: "month",
        byCategory: [{ key: "income.other", amount: "-150.00" }],
        byPayer: [
          {
            merchantKey: "CLAWBACK",
            merchant: "Clawback",
            amount: "-150.00",
            count: 1,
          },
        ],
        buckets: [],
      },
    } as unknown as Report;
    renderIncome(allReversed, {
      initial: "/reports?tab=income&incomeView=donut",
    });

    expect(
      screen.getByText(
        "More income was reversed than came in, so there's nothing to draw. The list shows each amount.",
      ),
    ).toBeInTheDocument();
    expect(screen.queryByRole("figure")).not.toBeInTheDocument();
    expect(
      screen.getByRole("list", {
        name: "Each income category's share of income",
      }),
    ).toHaveTextContent("-$150");
  });

  it("tableViewListsEveryLineAndDrillsCategoryPayerAndNoPayer", async () => {
    const { onDrill } = renderIncome(sampleReport, {
      initial: "/reports?tab=income&incomeView=table",
    });

    const catTable = screen.getByRole("table", { name: "Income by category" });
    expect(within(catTable).getByText("Net income")).toBeInTheDocument();
    expect(within(catTable).getByText("$2,745")).toBeInTheDocument();
    await userEvent.click(
      within(catTable).getByRole("button", {
        name: "Show the transactions for Other income",
      }),
    );
    expect(onDrill).toHaveBeenLastCalledWith(
      incomeDrill(baseParams, "income.other", {
        title: "Other income",
        total: "-$300",
      }),
    );

    await userEvent.click(screen.getByRole("radio", { name: "By payer" }));
    const payerTable = screen.getByRole("table", { name: "Income by payer" });
    expect(within(payerTable).getByText("Acme Payroll")).toBeInTheDocument();
    expect(within(payerTable).getByText("No payer")).toBeInTheDocument();
    await userEvent.click(
      within(payerTable).getByRole("button", {
        name: "Show the transactions for No payer",
      }),
    );
    expect(onDrill).toHaveBeenLastCalledWith(
      expect.objectContaining({
        target: { flow: "income", noMerchant: true },
      }),
    );
  });

  it("showsFilteredAndUnfilteredEmptyStates", () => {
    const empty = {
      ...sampleReport,
      income: {
        total: "0.00",
        unit: "month",
        byCategory: [],
        byPayer: [],
        buckets: [],
      },
    } as unknown as Report;

    const { unmount } = renderIncome(empty);
    expect(
      screen.getAllByText("No income in this period.").length,
    ).toBeGreaterThan(0);
    unmount();

    renderIncome(empty, {
      params: {
        ...baseParams,
        merchantKeys: ["NONE"],
        tagIds: [],
        untagged: false,
      },
    });
    expect(
      screen.getAllByText("No income matches these filters.").length,
    ).toBeGreaterThan(0);
  });
});
