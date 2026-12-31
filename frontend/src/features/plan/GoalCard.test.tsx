import { DndContext } from "@dnd-kit/core";
import { SortableContext } from "@dnd-kit/sortable";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { MemoryRouter } from "react-router";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { GoalCard, GoalCardPreview } from "@/features/plan/GoalCard";
import { meQueryKey } from "@/lib/me";
import type { PlanStep } from "@/lib/plan";
import { wholeText } from "@/test/whole-text";

const context = { currency: "USD", ladder: [] };
/** Far enough out that no estimate has retired by itself. */
const moveOut: PlanStep = {
  id: "g1",
  kind: "goal",
  action: "goal",
  number: 2,
  name: "Our first place",
  target: "4500.00",
  targetDate: "2097-10-01",
  status: "later",
  projection: "projected",
  projectedOn: "2097-06-01",
  reachable: true,
  eventPreset: "move_out",
  monthlyCostChange: "1650.00",
  costChangeState: "upcoming",
  costChangeAutoRetiresOn: "2097-12-01",
};
const daycare: PlanStep = {
  ...moveOut,
  number: 0,
  name: "Daycare ends",
  target: "0.00",
  projection: "unknown",
  projectedOn: undefined,
  eventPreset: "custom",
  monthlyCostChange: "-1200.00",
};

let patches: unknown[] = [];
let answer: () => Response;

const card = (step: PlanStep, client: QueryClient) => (
  <QueryClientProvider client={client}>
    <MemoryRouter>
      <DndContext>
        <SortableContext items={["g1"]}>
          <ul>
            <GoalCard
              step={step}
              context={context}
              moves={{}}
              onMove={vi.fn()}
              onEdit={vi.fn()}
            />
          </ul>
        </SortableContext>
      </DndContext>
    </MemoryRouter>
  </QueryClientProvider>
);

function show(step: PlanStep, role = "member") {
  const client = new QueryClient({
    defaultOptions: { queries: { retry: false, staleTime: Infinity } },
  });
  client.setQueryData(meQueryKey, { id: "u1", role, timeZone: "UTC" });
  const { rerender } = render(card(step, client));
  return (next: PlanStep) => rerender(card(next, client));
}

const openMenu = () =>
  userEvent.click(screen.getByRole("button", { name: /^More for/ }));
const restore = () =>
  screen.queryByRole("menuitem", { name: "Restore estimate" });
const useReal = () =>
  screen.queryByRole("button", { name: "Use real spending now" });

beforeEach(() => {
  patches = [];
  answer = () => new Response(null, { status: 204 });
  document.cookie = "XSRF-TOKEN=test-token";
  vi.stubGlobal(
    "fetch",
    vi.fn(async (path: string, init: RequestInit = {}) => {
      if (path !== "/api/v1/plan/goals/g1" || init.method !== "PATCH")
        throw new Error(`Unexpected fetch: ${path}`);
      patches.push(JSON.parse(String(init.body)));
      return answer();
    }),
  );
});
afterEach(() => {
  vi.unstubAllGlobals();
  document.cookie = "XSRF-TOKEN=; expires=Thu, 01 Jan 1970 00:00:00 GMT";
});

describe("a life event's badge and change", () => {
  it("namesThePresetAndWhatItAdds", () => {
    show(moveOut);
    expect(screen.getByText("Move out")).toBeInTheDocument();
    expect(screen.queryByText("Personal goal")).not.toBeInTheDocument();
    expect(screen.getByText("+$1,650/mo after Oct 2097")).toBeInTheDocument();
    expect(screen.getByRole("listitem")).toHaveAttribute("id", "step-2");
  });

  it("aPlainGoalStaysAPersonalGoal", () => {
    show({
      ...moveOut,
      eventPreset: undefined,
      monthlyCostChange: undefined,
      costChangeState: undefined,
    });
    expect(screen.getByText("Personal goal")).toBeInTheDocument();
    expect(screen.queryByText(/\/mo after/)).not.toBeInTheDocument();
  });

  it("theDraggedCardSaysTheSame", () => {
    render(<GoalCardPreview step={daycare} context={context} />);
    expect(screen.getByText("Life event")).toBeInTheDocument();
    expect(screen.getByText("-$1,200/mo after Oct 2097")).toBeInTheDocument();
    expect(screen.getByText("Upcoming")).toBeInTheDocument();
  });
});

describe("a change with nothing to save for", () => {
  it.each([
    ["upcoming", "later", "Upcoming"],
    ["active", "later", "Estimate active"],
    ["retired", "done", "Done"],
  ])("%sReads%s", (costChangeState, status, word) => {
    show({ ...daycare, costChangeState, status });
    expect(screen.getByText(word)).toBeInTheDocument();
    expect(screen.getByText("Monthly cost change only")).toBeInTheDocument();
    expect(screen.getByText(wholeText("From Oct 1, 2097"))).toBeInTheDocument();
  });

  it("hasNoPaceNoTargetAndNoSharedId", () => {
    show({ ...daycare, reachable: false });
    expect(screen.queryByText(/Not reachable|Later|\$0/)).toBeNull();
    const item = screen.getByRole("listitem");
    expect(item).not.toHaveAttribute("id");
    expect(item).toHaveAttribute("tabindex", "-1");
  });
});

describe("once the event's date has come", () => {
  const active = { ...moveOut, costChangeState: "active" };

  it("usingRealSpendingRetiresTheEstimateAndKeepsFocus", async () => {
    const update = show(active);
    expect(
      screen.getByText(wholeText(/uses \+\$1,650\/mo until Dec 1, 2097/)),
    ).toBeInTheDocument();
    await userEvent.click(useReal()!);
    await waitFor(() => expect(patches).toEqual([{ retireCostChange: true }]));
    update({
      ...active,
      costChangeState: "retired",
      costChangeRetiredOn: "2097-10-05",
    });
    expect(screen.getByRole("listitem")).toHaveFocus();
  });

  it("aFailureIsSaidOnTheCard", async () => {
    answer = () =>
      Response.json({ status: 500, error: "internal_error" }, { status: 500 });
    show(active);
    await userEvent.click(useReal()!);
    expect(await screen.findByRole("alert")).toHaveTextContent(
      "Something went wrong on our end. Try again.",
    );
    expect(useReal()).toBeEnabled();
  });

  it("aGuestOnlyReadsIt", () => {
    show(active, "guest");
    expect(screen.getByText("Your estimate still counts")).toBeInTheDocument();
    expect(useReal()).not.toBeInTheDocument();
  });
});

describe("once real spending has taken over", () => {
  const byHand = {
    ...moveOut,
    costChangeState: "retired",
    costChangeRetiredOn: "2097-10-05",
  };

  it("markedByHandItCanBeRestored", async () => {
    show(byHand);
    expect(screen.getByText("Real spending active")).toBeInTheDocument();
    expect(screen.getByText("Since Oct 5, 2097")).toBeInTheDocument();
    await openMenu();
    await userEvent.click(restore()!);
    await waitFor(() => expect(patches).toEqual([{ retireCostChange: false }]));
  });

  it("byItselfItShowsThatDateAndStays", async () => {
    show({ ...byHand, costChangeRetiredOn: undefined });
    expect(screen.getByText("Since Dec 1, 2097")).toBeInTheDocument();
    await openMenu();
    expect(restore()).not.toBeInTheDocument();
  });

  it("pastItsTimeThereIsNothingToRestore", async () => {
    show({
      ...byHand,
      targetDate: "2020-10-01",
      costChangeRetiredOn: "2020-10-05",
      costChangeAutoRetiresOn: "2020-12-01",
    });
    expect(screen.getByText("Since Oct 5, 2020")).toBeInTheDocument();
    await openMenu();
    expect(restore()).not.toBeInTheDocument();
  });

  it("aGuestHasNoMenu", () => {
    show(byHand, "guest");
    expect(screen.getByText("Real spending active")).toBeInTheDocument();
    expect(screen.queryByRole("button")).not.toBeInTheDocument();
  });
});
