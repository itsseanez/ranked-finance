import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { fireEvent, render } from "@testing-library/react";
import { cloneElement, isValidElement, type ReactNode } from "react";
import { MemoryRouter } from "react-router";
import { describe, expect, it, vi } from "vitest";
import type { Report } from "@/features/reports/api";
import { IncomeSpendingSection } from "@/features/reports/IncomeSpendingSection";
import { bucketFlowDrill } from "@/features/reports/drill";
import type { ReportParams } from "@/features/reports/url-state";
import { formatShortDateRange } from "@/lib/money";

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

const params: ReportParams = {
  period: { kind: "period", unit: "quarter", at: "2026-Q4" },
  scope: "household",
  accountIds: [],
  categoryKeys: [],
  merchantKeys: [],
  tagIds: [],
  untagged: false,
};

const report = {
  currency: "USD",
  from: "2026-10-01",
  to: "2026-12-25",
  incomeSpending: {
    unit: "week",
    noIncome: false,
    buckets: [
      {
        start: "2026-12-21",
        end: "2026-12-27",
        income: "3000.00",
        spending: "500.00",
        saved: "2500.00",
        savedSoFar: "2500.00",
      },
      {
        start: "2026-12-28",
        end: "2026-12-31",
        income: null,
        spending: null,
        saved: null,
        savedSoFar: null,
      },
    ],
  },
} as unknown as Report;

describe("IncomeSpendingSection", () => {
  it("clickingAnIncomeOrSpendingBarCallsOnDrill", () => {
    const onDrill = vi.fn();
    const { container } = render(
      <QueryClientProvider client={new QueryClient()}>
        <MemoryRouter>
          <IncomeSpendingSection
            report={report}
            params={params}
            nameOf={(k) => k ?? ""}
            onDrill={onDrill}
          />
        </MemoryRouter>
      </QueryClientProvider>,
    );

    const series = container.querySelectorAll(".recharts-bar");
    expect(series).toHaveLength(2);

    const incomeBars = series[0].querySelectorAll(".recharts-bar-rectangle");
    const spendingBars = series[1].querySelectorAll(".recharts-bar-rectangle");
    // Only the bucket with values gets a drawn bar; the future null bucket does not.
    expect(incomeBars).toHaveLength(1);
    expect(spendingBars).toHaveLength(1);

    const weekLabel = formatShortDateRange("2026-12-21", "2026-12-27");
    fireEvent.click(incomeBars[0].querySelector("path, rect") ?? incomeBars[0]);
    expect(onDrill).toHaveBeenLastCalledWith(
      bucketFlowDrill(
        params,
        { start: "2026-12-21", end: "2026-12-27" },
        "2026-12-25",
        "income",
        { title: `Income, ${weekLabel}`, total: "$3,000" },
      ),
    );

    fireEvent.click(
      spendingBars[0].querySelector("path, rect") ?? spendingBars[0],
    );
    expect(onDrill).toHaveBeenLastCalledWith(
      bucketFlowDrill(
        params,
        { start: "2026-12-21", end: "2026-12-27" },
        "2026-12-25",
        "spending",
        { title: `Spending, ${weekLabel}`, total: "$500" },
      ),
    );
    expect(onDrill).toHaveBeenCalledTimes(2);
  });
});
