import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { render, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import type { ReactNode } from "react";
import { MemoryRouter } from "react-router";
import { describe, expect, it } from "vitest";
import { PlanPage } from "@/features/plan/PlanPage";
import { ReachedLine } from "@/features/plan/ReachedLine";
import { StepCard } from "@/features/plan/StepCard";
import { meQueryKey } from "@/lib/me";
import type { AfterEventTargetView, PlanStep, PlanView } from "@/lib/plan";
import { planQueryKey, ranksQueryKey } from "@/lib/query-keys";
import type { RankView } from "@/lib/ranks";
import { wholeText } from "@/test/whole-text";

const ladder: RankView[] = [
  { key: "silver", name: "Silver", state: "reached" },
  { key: "gold", name: "Gold", state: "in_progress" },
];
const context = { currency: "USD", ladder };
const afterEvent: AfterEventTargetView = {
  target: "12600.00",
  eventName: "Move out",
  eventDate: "2097-10-01",
  eventCount: 1,
};
const gold: PlanStep = {
  id: "gold:save_emergency_fund",
  kind: "rank",
  rank: "gold",
  number: 1,
  action: "save_emergency_fund",
  target: "9000.00",
  current: "4000.00",
  status: "now",
  afterEvent,
};
const REAL = /Your rank only changes once real spending shows up\./;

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

describe("Gold's step", () => {
  const showStep = (over: Partial<PlanStep> = {}) =>
    show(
      <ol>
        <StepCard step={{ ...gold, ...over }} context={context} />
      </ol>,
    );
  const amount = (term: string) =>
    screen.getByText(wholeText(term)).parentElement?.querySelector("dd");

  it("showsBothTargetsForOneEvent", () => {
    showStep();
    expect(amount("Gold today")).toHaveTextContent("$9,000");
    expect(amount("After Move out (Oct 2097)")).toHaveTextContent("$12,600");
    expect(
      screen.getByText(wholeText(/^Build toward \$12,600 before Oct 2097/)),
    ).toHaveTextContent(REAL);
  });

  it("severalEventsShareOneTarget", () => {
    showStep({ afterEvent: { ...afterEvent, eventCount: 2 } });
    expect(amount("After planned events")).toHaveTextContent("$12,600");
    expect(screen.queryByText(/Move out/)).not.toBeInTheDocument();
  });

  it("aLowerTargetWaitsForRealSpending", () => {
    showStep({ afterEvent: { ...afterEvent, target: "5400.00" } });
    expect(
      screen.getByText(wholeText(/^The target comes down once/)),
    ).toHaveTextContent(REAL);
    expect(screen.queryByText(/Build toward/)).not.toBeInTheDocument();
  });

  it("withNoEventThereIsOneTarget", () => {
    showStep({ afterEvent: undefined });
    expect(screen.queryByText("Gold today")).not.toBeInTheDocument();
  });

  it("aDoneStepHasNoSharedId", () => {
    showStep({ number: 0, status: "done" });
    expect(screen.getByRole("listitem")).not.toHaveAttribute("id");
  });
});

describe("a reached Gold", () => {
  const showReached = (over: Partial<PlanStep> = {}) =>
    show(
      <ReachedLine
        reachedKeys={["silver", "gold"]}
        names={["Silver", "Gold"]}
        steps={[{ ...gold, number: 0, status: "done", ...over }]}
        context={context}
      />,
    );

  it("showsTheNewTargetWithoutOpeningAndInItsRow", async () => {
    showReached({ current: "9500.00" });
    expect(
      screen.getByText(
        wholeText("Gold today: $9,000 · After Move out (Oct 2097): $12,600"),
      ),
    ).toBeVisible();
    expect(screen.getByText(REAL)).toBeVisible();
    await userEvent.click(screen.getByRole("button", { name: /Show steps/ }));
    const row = within(screen.getByRole("listitem"));
    expect(row.getByText("Gold today")).toBeVisible();
    expect(row.getByText("$12,600")).toBeVisible();
  });

  it("severalEventsReadAsPlannedEvents", () => {
    showReached({ afterEvent: { ...afterEvent, eventCount: 3 } });
    expect(
      screen.getByText(
        wholeText("Gold today: $9,000 · After planned events: $12,600"),
      ),
    ).toBeInTheDocument();
  });

  it("isQuietWithNoEvent", () => {
    showReached({ afterEvent: undefined });
    expect(screen.queryByText(/Gold today/)).not.toBeInTheDocument();
  });
});

it("aCostChangeAloneIsNotAStepLeft", () => {
  show(<PlanPage />, {
    currency: "USD",
    reached: ["silver"],
    route: [
      { kind: "rank", rank: "gold", steps: [gold] },
      {
        kind: "goals",
        afterRank: "gold",
        steps: [
          {
            id: "g1",
            kind: "goal",
            action: "goal",
            number: 0,
            name: "Daycare ends",
            target: "0.00",
            targetDate: "2097-09-01",
            status: "later",
            monthlyCostChange: "-1200.00",
            costChangeState: "upcoming",
          },
        ],
      },
    ],
  });
  expect(screen.getByText("Daycare ends")).toBeInTheDocument();
  expect(screen.getByText("1 step left")).toBeInTheDocument();
});
