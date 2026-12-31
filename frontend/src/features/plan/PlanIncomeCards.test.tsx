import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { render, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import type { ReactNode } from "react";
import { MemoryRouter } from "react-router";
import { afterEach, describe, expect, it, vi } from "vitest";
import { ExtraPayCard } from "@/features/plan/ExtraPayCard";
import { PlanPage } from "@/features/plan/PlanPage";
import { WorkMoreCard } from "@/features/plan/WorkMoreCard";
import { meQueryKey } from "@/lib/me";
import type { ExtraPay, PlanStep, PlanView, WorkMore } from "@/lib/plan";
import { planQueryKey, ranksQueryKey } from "@/lib/query-keys";
import type { RankView } from "@/lib/ranks";
import { wholeText } from "@/test/whole-text";

const ladder: RankView[] = [
  { key: "silver", name: "Silver", state: "reached" },
  { key: "gold", name: "Gold", state: "in_progress" },
];
const context = { currency: "USD", ladder };

const fund: PlanStep = {
  id: "gold:save_emergency_fund",
  kind: "rank",
  number: 1,
  rank: "gold",
  action: "save_emergency_fund",
  target: "9000.00",
  status: "now",
  partCount: 1,
};
const goal: PlanStep = {
  id: "g1",
  kind: "goal",
  number: 1,
  action: "goal",
  name: "Trip to Japan",
  status: "now",
};

const planWith = (step: PlanStep, over: Partial<PlanView> = {}): PlanView => ({
  currency: "USD",
  reached: ["silver"],
  route: [{ kind: "rank", rank: "gold", steps: [step] }],
  ...over,
});

const extraPay: ExtraPay = {
  period: "current_month",
  steadyMonthly: "9200.00",
  earnedIncome: "13800.00",
  extraAmount: "4600.00",
  stepId: fund.id,
  stepDaysCloser: 14,
  rank: "gold",
  rankDaysCloser: 14,
};

/** Renders with the signed-in person's role known; any request fails the test. */
function show(children: ReactNode, role = "member", plan?: PlanView) {
  const fetch = vi.fn(async (path: string) => {
    throw new Error(`Unexpected fetch: ${path}`);
  });
  vi.stubGlobal("fetch", fetch);
  const client = new QueryClient({
    defaultOptions: { queries: { retry: false, staleTime: Infinity } },
  });
  client.setQueryData(meQueryKey, { id: "u1", role, timeZone: "UTC" });
  client.setQueryData(ranksQueryKey, { currency: "USD", ladder });
  if (plan) client.setQueryData(planQueryKey, plan);
  render(
    <QueryClientProvider client={client}>
      <MemoryRouter>{children}</MemoryRouter>
    </QueryClientProvider>,
  );
  return fetch;
}

afterEach(() => vi.unstubAllGlobals());

describe("ExtraPayCard", () => {
  const showExtra = (over: Partial<ExtraPay>, step = fund) =>
    show(
      <ExtraPayCard
        plan={planWith(step, { extraPay: { ...extraPay, ...over } })}
        context={context}
      />,
    );

  it("saysWhatCameInAndHowMuchCloserTheRankIs", () => {
    showExtra({});
    expect(
      screen.getByRole("heading", { name: "+$4,600 extra pay" }),
    ).toBeInTheDocument();
    expect(screen.getByText("This month")).toBeInTheDocument();
    expect(
      screen.getByText(wholeText("$13,800 came in vs. $9,200 steady")),
    ).toBeInTheDocument();
    expect(screen.getByText("Pulled Gold 14 days closer")).toBeInTheDocument();
    // Gold's only step would say the same thing twice.
    expect(screen.queryByText(/Step 1/)).not.toBeInTheDocument();
  });

  it("aGoalAheadOfTheRankIsNamedToo", () => {
    showExtra({ period: "last_month", stepId: "g1", stepDaysCloser: 1 }, goal);
    expect(screen.getByText("Last month")).toBeInTheDocument();
    expect(screen.getByText("Pulled Gold 14 days closer")).toBeInTheDocument();
    expect(
      screen.getByText("Pulled Step 1 closer by 1 day"),
    ).toBeInTheDocument();
    expect(screen.getByText("Trip to Japan")).toBeInTheDocument();
  });

  it.each([0, undefined])("with%sDaysSavedItSaysWhereTheMoneyGoes", (days) => {
    showExtra({ stepDaysCloser: days, rankDaysCloser: days });
    expect(screen.getByText("Flows straight to Step 1")).toBeInTheDocument();
    expect(screen.getByText("Emergency fund to $9,000")).toBeInTheDocument();
    expect(screen.queryByText(/Pulled/)).not.toBeInTheDocument();
  });

  it("isHiddenWhileCashFlowBlocked", () => {
    show(
      <ExtraPayCard
        plan={planWith(fund, { cashFlowBlocked: true, extraPay })}
        context={context}
      />,
    );
    expect(screen.queryByRole("region")).not.toBeInTheDocument();
  });
});

const projected = (
  projectedOn: string,
  daysSooner?: number,
  monthsSooner?: number,
) => ({ projection: "projected", projectedOn, daysSooner, monthsSooner });

const workMore: WorkMore = {
  sourceId: "s1",
  sourceName: "Mercy Hospital",
  shiftPay: "180.00",
  estimated: true,
  stepId: fund.id,
  rank: "gold",
  baselineStep: projected("2027-06-28"),
  baselineRank: projected("2027-06-28"),
  scenarios: [
    {
      extraShifts: 1,
      addedMonthly: "720.00",
      step: projected("2027-06-14", 14, 0),
      rank: projected("2027-06-14", 14, 0),
    },
    {
      extraShifts: 2,
      addedMonthly: "1440.00",
      step: projected("2027-04-28", 61, 2),
      rank: projected("2027-04-28", 61, 2),
    },
    {
      extraShifts: 3,
      addedMonthly: "2160.00",
      step: projected("2027-03-28", 92, 3),
      rank: projected("2027-03-28", 92, 3),
    },
  ],
};

describe("WorkMoreCard", () => {
  const showWork = (
    over: Partial<WorkMore> = {},
    { role = "member", step = fund } = {},
  ) =>
    show(
      <WorkMoreCard
        plan={planWith(step, { workMore: { ...workMore, ...over } })}
        context={context}
      />,
      role,
    );

  it("switchingShiftsChangesThePayAndDatesWithNoRequest", async () => {
    const fetch = showWork();
    expect(screen.getByRole("radio", { name: "+1 shift" })).toBeChecked();
    expect(screen.getByText("from Mercy Hospital")).toBeInTheDocument();
    expect(screen.getByText(wholeText("+$720/mo"))).toBeInTheDocument();
    // Under a month apart, the days show.
    expect(screen.getByText("Jun 28, 2027")).toBeInTheDocument();
    expect(screen.getByText("Jun 14, 2027")).toBeInTheDocument();
    expect(screen.getByText("14 days sooner")).toBeInTheDocument();
    // Gold's only step has the same date, so Gold alone is shown.
    expect(screen.getAllByRole("listitem")).toHaveLength(1);

    await userEvent.click(screen.getByRole("radio", { name: "+2 shifts" }));
    expect(screen.getByText(wholeText("+$1,440/mo"))).toBeInTheDocument();
    expect(screen.getByText("Apr 2027")).toBeInTheDocument();
    expect(screen.getByText("2 months sooner")).toBeInTheDocument();

    await userEvent.click(screen.getByRole("radio", { name: "+3 shifts" }));
    expect(screen.getByText(wholeText("+$2,160/mo"))).toBeInTheDocument();
    expect(screen.getByText("3 months sooner")).toBeInTheDocument();
    expect(fetch).not.toHaveBeenCalled();
  });

  it("aDateWhereThereWasNoneIsUnlocked", () => {
    showWork({
      baselineRank: { projection: "no_pace" },
      scenarios: [
        {
          extraShifts: 1,
          addedMonthly: "720.00",
          rank: projected("2028-02-01"),
        },
      ],
    });
    expect(screen.getByText("No date yet")).toBeInTheDocument();
    expect(screen.getByText("Feb 2028")).toBeInTheDocument();
    expect(screen.getByText("Unlocks a date")).toBeInTheDocument();
  });

  it("aGoalAtStepOneGetsItsOwnDates", () => {
    showWork({ stepId: "g1" }, { step: goal });
    const [rank, step] = screen.getAllByRole("listitem");
    expect(within(rank).getByText("Gold")).toBeInTheDocument();
    expect(within(step).getByText("Trip to Japan")).toBeInTheDocument();
  });

  it("onlyAnEstimateIsCalledOne", () => {
    showWork({ estimated: false });
    expect(screen.getByText("Based on $180/shift")).toBeInTheDocument();
    expect(screen.queryByText("(estimated)")).not.toBeInTheDocument();
    expect(screen.getByRole("link", { name: /^Edit/ })).toHaveAttribute(
      "href",
      "/settings/income",
    );
  });

  it("aGuestSeesNoEditLink", () => {
    showWork({}, { role: "guest" });
    expect(screen.getByText("(estimated)")).toBeInTheDocument();
    expect(screen.queryByRole("link")).not.toBeInTheDocument();
  });

  it("gigWorkUsesSessionWordingAndCompactButtons", async () => {
    showWork({
      sourceName: "Rideshare",
      sourceType: "gig",
      shiftPay: "90.00",
      estimated: false,
      scenarios: [
        {
          extraShifts: 1,
          addedMonthly: "360.00",
          rank: projected("2027-06-14", 14, 0),
        },
        {
          extraShifts: 2,
          addedMonthly: "720.00",
          rank: projected("2027-04-28", 61, 2),
        },
        {
          extraShifts: 3,
          addedMonthly: "1080.00",
          rank: projected("2027-03-28", 92, 3),
        },
      ],
    });
    expect(
      screen.getByRole("group", { name: "Extra sessions a week" }),
    ).toBeInTheDocument();
    expect(screen.getByText("With sessions")).toBeInTheDocument();
    expect(screen.getByText("Based on $90/session")).toBeInTheDocument();
    expect(
      screen.getByRole("link", { name: "Edit extra session pay in Settings" }),
    ).toBeInTheDocument();
    await userEvent.click(screen.getByRole("radio", { name: "+2 sessions" }));
    expect(screen.getByText(wholeText("+$720/mo"))).toBeInTheDocument();
  });
});

describe("Free for your plan", () => {
  const money = {
    freePerMonth: "3200.00",
    income: "9200.00",
    expenses: "6000.00",
    months: 6,
  };
  const card = () =>
    within(screen.getByRole("region", { name: "Free for your plan" }));

  it("steadyPayNamesTheFirstThreeSources", () => {
    const plan = planWith(fund, {
      ...money,
      incomeMode: "steady",
      incomeSummary: ["Acme", "Bar", "Rides", "Tutoring"].map((name, i) => ({
        id: name,
        name,
        monthlyAmount: `${i + 1}00.00`,
        earnerName: i === 0 ? "Alex" : undefined,
      })),
    });
    show(<PlanPage />, "member", plan);
    expect(card().getByText("Steady pay")).toBeInTheDocument();
    expect(
      card().getByText("Expenses averaged over 6 complete months"),
    ).toBeInTheDocument();
    expect(card().getByText(wholeText("Acme · Alex"))).toBeInTheDocument();
    expect(card().getByText("Rides")).toBeInTheDocument();
    expect(card().queryByText("Tutoring")).not.toBeInTheDocument();
    expect(card().getByRole("link", { name: "+1 more" })).toBeInTheDocument();
    expect(card().getByRole("link", { name: "Manage income" })).toHaveAttribute(
      "href",
      "/settings/income",
    );
    expect(card().queryByText("Set up steady pay")).not.toBeInTheDocument();
  });

  it("anAverageOffersSteadyPayButNotToAGuest", () => {
    const plan = planWith(fund, { ...money, incomeMode: "history" });
    show(<PlanPage />, "member", plan);
    expect(card().getByText("History avg")).toBeInTheDocument();
    expect(card().getByText("Set up steady pay")).toBeInTheDocument();
  });

  it("aGuestIsOnlyOfferedALook", () => {
    const plan = planWith(fund, { ...money, incomeMode: "history" });
    show(<PlanPage />, "guest", plan);
    expect(card().queryByText("Set up steady pay")).not.toBeInTheDocument();
    expect(
      card().getByRole("link", { name: "View income" }),
    ).toBeInTheDocument();
  });
});
