import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { render, screen, within } from "@testing-library/react";
import type { ReactNode } from "react";
import { MemoryRouter } from "react-router";
import { describe, expect, it } from "vitest";
import { PlanPage } from "@/features/plan/PlanPage";
import { PlanRoute } from "@/features/plan/PlanRoute";
import { SpendLessCard } from "@/features/plan/SpendLessCard";
import { meQueryKey } from "@/lib/me";
import type { PlanSection, PlanView } from "@/lib/plan";
import { planQueryKey, ranksQueryKey } from "@/lib/query-keys";
import type { RankView } from "@/lib/ranks";
import { wholeText } from "@/test/whole-text";

const ladder: RankView[] = [
  { key: "silver", name: "Silver", state: "reached" },
  { key: "gold", name: "Gold", state: "in_progress" },
];
const context = { currency: "USD", ladder };

const cashFlow: PlanSection = {
  kind: "cash_flow",
  recovery: false,
  steps: [
    {
      id: "cash_flow:spend_less_than_income",
      kind: "cash_flow",
      number: 1,
      action: "spend_less_than_income",
      status: "now",
      projection: "unknown",
      reachable: true,
      current: "5440.00",
      target: "4800.00",
      spendingGuard: {
        monthlyGap: "640.00",
        averageIncome: "4800.00",
        averageExpenses: "5440.00",
        months: ["2026-10", "2026-11"],
        topCategories: [
          {
            key: "housing.rent",
            name: "Rent",
            monthlyAmount: "1523.20",
            sharePercent: 28,
          },
          {
            key: "food.restaurants",
            name: "Restaurants",
            monthlyAmount: "420.00",
            sharePercent: 8,
          },
        ],
      },
    },
  ],
};

const blocked: PlanView = {
  currency: "USD",
  reached: ["silver"],
  cashFlowBlocked: true,
  freePerMonth: "0.00",
  income: "4900.00",
  expenses: "5300.00",
  months: 6,
  incomeMode: "history",
  route: [
    cashFlow,
    {
      kind: "goals",
      afterRank: "silver",
      steps: [
        {
          id: "g1",
          kind: "goal",
          number: 2,
          action: "goal",
          name: "Trip to Japan",
          target: "5000.00",
          targetDate: "2027-10-01",
          status: "waiting",
          projection: "waiting",
          reachable: true,
        },
      ],
    },
    {
      kind: "rank",
      rank: "gold",
      steps: [
        {
          id: "gold:save_emergency_fund",
          kind: "rank",
          number: 3,
          rank: "gold",
          action: "save_emergency_fund",
          current: "4000.00",
          target: "9000.00",
          percent: 44,
          status: "waiting",
          projection: "waiting",
          reachable: true,
        },
      ],
    },
  ],
};

function show(children: ReactNode, plan?: PlanView) {
  const client = new QueryClient({
    defaultOptions: { queries: { retry: false, staleTime: Infinity } },
  });
  client.setQueryData(meQueryKey, {
    id: "u1",
    role: "member",
    timeZone: "UTC",
  });
  client.setQueryData(ranksQueryKey, { currency: "USD", ladder });
  if (plan) client.setQueryData(planQueryKey, plan);
  render(
    <QueryClientProvider client={client}>
      <MemoryRouter>{children}</MemoryRouter>
    </QueryClientProvider>,
  );
}

describe("SpendLessCard", () => {
  const amountOf = (label: string) =>
    screen.getByText(label).nextElementSibling;

  it("showsTheGapTheTwoMonthsAndWhatIsBehindIt", () => {
    show(<SpendLessCard section={cashFlow} context={context} />);
    const card = screen.getByRole("region", { name: "Cash flow" });
    expect(within(card).getByText("Locked")).toBeInTheDocument();
    expect(
      screen.getByRole("heading", { name: "Spend less than you bring in" }),
    ).toBeInTheDocument();
    expect(
      screen.getByText(
        wholeText(
          "In Oct and Nov 2026, spending topped earned income. Your other steps wait until cash flow is positive.",
        ),
      ),
    ).toBeInTheDocument();
    expect(amountOf("Monthly gap")).toHaveTextContent("-$640/mo");
    expect(amountOf("Avg spending")).toHaveTextContent("$5,440/mo");
    expect(amountOf("Avg earned income")).toHaveTextContent("$4,800/mo");
    // Spending against income isn't progress.
    expect(screen.queryByRole("progressbar")).not.toBeInTheDocument();
  });

  it("isTheLinkTargetForStepOne", () => {
    show(<SpendLessCard section={cashFlow} context={context} />);
    const step = document.getElementById("step-1");
    expect(step).toHaveAttribute("aria-current", "step");
    expect(step).toHaveAttribute("tabindex", "-1");
  });

  it("eachCategoryOpensItsSpendingOnReports", () => {
    show(<SpendLessCard section={cashFlow} context={context} />);
    expect(
      screen.getByRole("link", { name: "Rent $1,523/mo 28% of spending" }),
    ).toHaveAttribute(
      "href",
      "/reports?tab=spending&scope=household&categoryKey=housing.rent&from=2026-10-01&to=2026-11-30",
    );
    expect(screen.getByRole("link", { name: /^Restaurants/ })).toHaveAttribute(
      "href",
      "/reports?tab=spending&scope=household&categoryKey=food.restaurants&from=2026-10-01&to=2026-11-30",
    );
    expect(
      screen.getByRole("link", { name: "Open cash flow report" }),
    ).toHaveAttribute("href", "/reports?tab=cash_flow");
  });

  it("handlesLeapYearFebruaryEndDate", () => {
    const leap: PlanSection = {
      ...cashFlow,
      steps: cashFlow.steps?.map((s) => ({
        ...s,
        spendingGuard: s.spendingGuard && {
          ...s.spendingGuard,
          months: ["2028-01", "2028-02"],
        },
      })),
    };
    show(<SpendLessCard section={leap} context={context} />);
    expect(screen.getByRole("link", { name: /^Rent/ })).toHaveAttribute(
      "href",
      "/reports?tab=spending&scope=household&categoryKey=housing.rent&from=2028-01-01&to=2028-02-29",
    );
  });
});

describe("a plan waiting on cash flow", () => {
  const route = (plan: PlanView) =>
    show(<PlanRoute plan={plan} context={context} onEditGoal={() => {}} />);

  it("leadsTheRouteAndNothingBelowItIsLate", () => {
    route(blocked);
    expect(
      screen.getAllByRole("heading", { level: 4 }).map((h) => h.textContent),
    ).toEqual([
      "Spend less than you bring in",
      "Trip to Japan",
      "Emergency fund to $9,000",
    ]);
    expect(screen.getAllByText("Waiting")).toHaveLength(2);
    expect(
      screen.getAllByText("Waiting until cash flow is positive"),
    ).toHaveLength(2);
    expect(screen.getByText("Target October 2027")).toBeInTheDocument();
    expect(screen.queryByText(/not reachable/i)).not.toBeInTheDocument();
    expect(
      screen.queryByText("Not at your current pace"),
    ).not.toBeInTheDocument();
    expect(screen.queryByText("On track")).not.toBeInTheDocument();
  });

  it("aWaitingGoalNeverShowsTheAlarmOrOptions", () => {
    // Even if the server sent both, waiting wins.
    const [guard, goals, gold] = blocked.route ?? [];
    route({
      ...blocked,
      route: [
        guard,
        {
          ...goals,
          steps: goals.steps?.map((s) => ({
            ...s,
            reachable: false,
            options: {
              smallerGoal: {
                reachableAmount: "3000.00",
                targetDate: "2027-10-01",
              },
            },
          })),
        },
        gold,
      ],
    });
    expect(screen.queryByText(/not reachable/i)).not.toBeInTheDocument();
    expect(screen.queryByText("Ways to make this work")).toBeNull();
  });

  it("isNotAFinishedRouteWhenItIsTheOnlyStep", () => {
    route({ ...blocked, route: [cashFlow] });
    expect(screen.queryByText("Every rank is reached")).not.toBeInTheDocument();
    expect(
      screen.getByRole("region", { name: "Cash flow" }),
    ).toBeInTheDocument();
  });

  it("nothingIsFreeAndStepOneSaysWhy", () => {
    show(<PlanPage />, blocked);
    const free = screen.getByRole("region", { name: "Free for your plan" });
    expect(within(free).getByText("$0")).toBeInTheDocument();
    expect(within(free).getByText("$4,900")).toBeInTheDocument();
    expect(within(free).getByText("$5,300")).toBeInTheDocument();
    expect(
      within(free).getByText(
        wholeText(
          "Paused while spending exceeds income. Step 1 shows where the gap is.",
        ),
      ),
    ).toBeInTheDocument();
    expect(within(free).getByRole("link", { name: "Step 1" })).toHaveAttribute(
      "href",
      "#step-1",
    );
  });
});
