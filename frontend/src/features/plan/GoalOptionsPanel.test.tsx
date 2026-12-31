import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import type { ReactNode } from "react";
import { MemoryRouter } from "react-router";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { GoalOptionsPanel } from "@/features/plan/GoalOptionsPanel";
import { PlanPage } from "@/features/plan/PlanPage";
import { meQueryKey } from "@/lib/me";
import type { GoalOptionsView, PlanStep, PlanView } from "@/lib/plan";
import { planQueryKey, ranksQueryKey } from "@/lib/query-keys";
import { wholeText } from "@/test/whole-text";

const PATCH = "PATCH /api/v1/plan/goals/g1";

type Call = { route: string; body: unknown };
let calls: Call[] = [];

/** Fake API keyed by "METHOD /path"; anything else fails the test. */
function stubFetch(handlers: Record<string, () => Response>) {
  vi.stubGlobal(
    "fetch",
    vi.fn(async (path: string, init: RequestInit = {}) => {
      const route = `${init.method ?? "GET"} ${path}`;
      calls.push({
        route,
        body: typeof init.body === "string" ? JSON.parse(init.body) : undefined,
      });
      const handler = handlers[route];
      if (!handler) throw new Error(`Unexpected fetch: ${route}`);
      return handler();
    }),
  );
}
const patches = () => calls.filter((c) => c.route === PATCH);
const noContent = () => new Response(null, { status: 204 });

const options: GoalOptionsView = {
  laterDate: {
    projectedOn: "2028-08-20",
    targetAmount: "15000.00",
    monthsLater: 10,
  },
  smallerGoal: { reachableAmount: "11200.00", targetDate: "2027-10-01" },
  spendLess: {
    monthlyReduction: "180.00",
    targetDate: "2027-10-01",
    categories: [
      { key: "food.restaurants", name: "Restaurants", monthlyAmount: "420.00" },
      {
        key: "shopping.general",
        name: "General shopping",
        monthlyAmount: "210.40",
      },
    ],
  },
  extraShifts: {
    extraShiftsPerWeek: 1,
    sourceName: "Mercy Hospital",
    shiftPay: "180.00",
    estimated: true,
    addedMonthly: "720.00",
    projectedOn: "2027-06-20",
  },
};

const goal: PlanStep = {
  id: "g1",
  kind: "goal",
  number: 1,
  action: "goal",
  name: "House down payment",
  target: "15000.00",
  targetDate: "2027-10-01",
  status: "now",
  projection: "projected",
  projectedOn: "2028-08-20",
  reachable: false,
  options,
};

function show(children: ReactNode, role = "member", plan?: PlanView) {
  const client = new QueryClient({
    defaultOptions: { queries: { retry: false, staleTime: Infinity } },
  });
  client.setQueryData(meQueryKey, { id: "u1", role, timeZone: "UTC" });
  client.setQueryData(ranksQueryKey, { currency: "USD", ladder: [] });
  if (plan) client.setQueryData(planQueryKey, plan);
  render(
    <QueryClientProvider client={client}>
      <MemoryRouter>{children}</MemoryRouter>
    </QueryClientProvider>,
  );
}

const showPanel = (over: Partial<GoalOptionsView> = {}, role?: string) =>
  show(
    <GoalOptionsPanel
      step={goal}
      options={{ ...options, ...over }}
      currency="USD"
    />,
    role,
  );

beforeEach(() => {
  calls = [];
  // The CSRF cookie is already there, so apiFetch doesn't fetch /me first.
  document.cookie = "XSRF-TOKEN=test-token";
});

afterEach(() => {
  vi.unstubAllGlobals();
  document.cookie = "XSRF-TOKEN=; expires=Thu, 01 Jan 1970 00:00:00 GMT";
});

describe("GoalOptionsPanel", () => {
  it("offersEveryOptionInTheSameOrder", () => {
    showPanel();
    const titles = [
      "Reach $15,000 by Aug 2028",
      "Save $11,200 by Oct 2027",
      "Spend $180/mo less to hit Oct 2027",
      "1 extra shift a week reaches it by Jun 2027",
    ].map((title) => screen.getByText(wholeText(title)));
    for (const [i, title] of titles.slice(1).entries())
      expect(
        titles[i].compareDocumentPosition(title) &
          Node.DOCUMENT_POSITION_FOLLOWING,
      ).toBeTruthy();
    expect(screen.getByText("+10 months at current pace")).toBeInTheDocument();
    expect(
      screen.getByText("+$720/mo from Mercy Hospital (estimated)"),
    ).toBeInTheDocument();
  });

  it("useTheLaterDateSendsOnlyTheDate", async () => {
    stubFetch({ [PATCH]: noContent });
    showPanel();
    await userEvent.click(screen.getByRole("button", { name: "Use Aug 2028" }));
    expect(patches().map((c) => c.body)).toEqual([
      { targetDate: "2028-08-20" },
    ]);
  });

  it("useTheSmallerTargetSendsOnlyTheAmount", async () => {
    stubFetch({ [PATCH]: noContent });
    showPanel();
    await userEvent.click(screen.getByRole("button", { name: "Use $11,200" }));
    expect(patches().map((c) => c.body)).toEqual([
      { targetAmount: "11200.00" },
    ]);
  });

  it("whileOneIsSavingNeitherCanBePressed", async () => {
    vi.stubGlobal(
      "fetch",
      vi.fn(() => new Promise(() => {})),
    );
    showPanel();
    await userEvent.click(screen.getByRole("button", { name: "Use Aug 2028" }));
    expect(screen.getByRole("button", { name: "Updating…" })).toBeDisabled();
    expect(screen.getByRole("button", { name: "Use $11,200" })).toBeDisabled();
  });

  it("aFailureIsSaidAndCanBeTriedAgain", async () => {
    stubFetch({
      [PATCH]: () =>
        Response.json({ error: "internal_error" }, { status: 500 }),
    });
    showPanel();
    await userEvent.click(screen.getByRole("button", { name: "Use $11,200" }));
    expect(await screen.findByRole("alert")).toHaveTextContent(
      "Something went wrong on our end. Try again.",
    );
    expect(screen.getByRole("button", { name: "Use $11,200" })).toBeEnabled();
  });

  it("categoriesOpenTheirSpendingOnReports", () => {
    showPanel();
    expect(
      screen.getByRole("link", { name: "Restaurants · $420/mo" }),
    ).toHaveAttribute(
      "href",
      "/reports?tab=spending&scope=household&categoryKey=food.restaurants&range=last_12_months",
    );
    expect(
      screen.getByRole("link", { name: "General shopping · $210/mo" }),
    ).toHaveAttribute(
      "href",
      "/reports?tab=spending&scope=household&categoryKey=shopping.general&range=last_12_months",
    );
  });

  it("anOptionThatIsNotSentIsNotShown", () => {
    showPanel({
      extraShifts: undefined,
      spendLess: { ...options.spendLess, categories: [] },
    });
    expect(screen.queryByText(/extra shift/)).not.toBeInTheDocument();
    expect(
      screen.getByText(wholeText("Spend $180/mo less to hit Oct 2027")),
    ).toBeInTheDocument();
    expect(screen.queryByRole("link")).not.toBeInTheDocument();
    expect(
      screen.queryByText("Good places to look first"),
    ).not.toBeInTheDocument();
  });

  it("aGuestReadsTheOptionsButCanNotUseThem", () => {
    showPanel({}, "guest");
    expect(
      screen.getByText(wholeText("Reach $15,000 by Aug 2028")),
    ).toBeInTheDocument();
    expect(screen.queryByRole("button")).not.toBeInTheDocument();
  });

  it("gigWorkUsesSessionWording", () => {
    showPanel({
      extraShifts: {
        ...options.extraShifts,
        sourceName: "Rideshare",
        sourceType: "gig",
        estimated: false,
      },
    });
    expect(
      screen.getByText(
        wholeText("1 extra session a week reaches it by Jun 2027"),
      ),
    ).toBeInTheDocument();
    expect(screen.getByText("+$720/mo from Rideshare")).toBeInTheDocument();
  });

  it("onceItWorksThePanelGoesAndFocusStaysOnTheGoal", async () => {
    const plan = (step: PlanStep): PlanView => ({
      currency: "USD",
      reached: [],
      route: [{ kind: "goals", steps: [step] }],
    });
    stubFetch({
      [PATCH]: noContent,
      "GET /api/v1/plan": () =>
        Response.json(
          plan({
            ...goal,
            targetDate: "2028-08-20",
            reachable: true,
            options: undefined,
          }),
        ),
      "GET /api/v1/ranks": () => Response.json({ currency: "USD", ladder: [] }),
    });
    show(<PlanPage />, "member", plan(goal));
    const card = document.getElementById("step-1") as HTMLElement;
    expect(
      within(card).getByText("Not reachable at this pace"),
    ).toBeInTheDocument();
    await userEvent.click(
      within(card).getByRole("button", { name: "Use Aug 2028" }),
    );
    expect(await within(card).findByText("On track")).toBeInTheDocument();
    expect(within(card).queryByText("Ways to make this work")).toBeNull();
    await waitFor(() => expect(card).toHaveFocus());
  });
});
