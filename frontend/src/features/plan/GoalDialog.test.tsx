import { render, screen, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import type { ReactNode } from "react";
import { MemoryRouter } from "react-router";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { GoalDialog } from "@/features/plan/GoalDialog";
import { PlanRoute } from "@/features/plan/PlanRoute";
import type { PlanStep, PlanView } from "@/lib/plan";
import type { RankView } from "@/lib/ranks";
import { meQueryKey } from "@/lib/me";

type Call = { method: string; path: string; body: unknown };
type Handler = (call: Call) => Response;

let calls: Call[] = [];

/** Fake API keyed by "METHOD /path"; anything else fails the test. */
function stubFetch(handlers: Record<string, Handler>) {
  vi.stubGlobal(
    "fetch",
    vi.fn(async (input: RequestInfo | URL, init: RequestInit = {}) => {
      const path = typeof input === "string" ? input : String(input);
      const method = (init.method ?? "GET").toUpperCase();
      const body =
        typeof init.body === "string" ? JSON.parse(init.body) : undefined;
      const call = { method, path, body };
      calls.push(call);
      const handler = handlers[`${method} ${path}`];
      if (!handler) throw new Error(`Unexpected fetch: ${method} ${path}`);
      return handler(call);
    }),
  );
}

const writes = () => calls.filter((c) => c.method !== "GET");

const ladder: RankView[] = [
  { key: "iron", name: "Iron", state: "reached" },
  { key: "bronze", name: "Bronze", state: "reached" },
  { key: "silver", name: "Silver", state: "reached" },
  { key: "gold", name: "Gold", state: "locked" },
  { key: "platinum", name: "Platinum", state: "locked" },
];

const goal = (id: string, name: string): PlanStep => ({
  id,
  kind: "goal",
  action: "goal",
  name,
  goalAfterRank: "gold",
  target: "5000.00",
  status: "not_started",
  reachable: true,
});

const rankStep: PlanStep = {
  id: "gold:save_emergency_fund",
  kind: "rank",
  rank: "gold",
  action: "save_emergency_fund",
  target: "9000.00",
  current: "4000.00",
  status: "now",
  percent: 44,
};

const plan: PlanView = {
  currency: "USD",
  payoffOrder: "highest_apr",
  reached: ["iron", "bronze", "silver"],
  reachedSteps: [],
  route: [
    { kind: "rank", rank: "gold", steps: [rankStep] },
    {
      kind: "goals",
      afterRank: "gold",
      steps: [goal("g1", "Trip to Japan"), goal("g2", "New laptop")],
    },
    { kind: "rank", rank: "platinum", steps: [] },
  ],
};

function withClient(children: ReactNode) {
  return (
    <QueryClientProvider
      client={(() => {
        const client = new QueryClient({
          defaultOptions: { queries: { retry: false } },
        });
        client.setQueryData(meQueryKey, { id: "u1", role: "member" });
        return client;
      })()}
    >
      <MemoryRouter>{children}</MemoryRouter>
    </QueryClientProvider>
  );
}

const savings = {
  id: "a1",
  name: "Ally Savings",
  kind: "cash",
  currency: "USD",
  balance: "1200.00",
};

beforeEach(() => {
  calls = [];
  // The CSRF cookie is already there, so apiFetch doesn't fetch /me first.
  document.cookie = "XSRF-TOKEN=test-token";
});

afterEach(() => {
  vi.unstubAllGlobals();
  document.cookie = "XSRF-TOKEN=; expires=Thu, 01 Jan 1970 00:00:00 GMT";
});

describe("GoalDialog", () => {
  it("nameAndAmountAreRequired", async () => {
    stubFetch({ "GET /api/v1/accounts": () => Response.json([savings]) });
    render(
      withClient(<GoalDialog plan={plan} ladder={ladder} onClose={vi.fn()} />),
    );

    await userEvent.click(screen.getByRole("button", { name: "Add goal" }));

    expect(screen.getByLabelText("Name")).toHaveAccessibleDescription(
      "Enter a name.",
    );
    expect(screen.getByLabelText("Target amount")).toHaveAccessibleDescription(
      "Enter an amount, like 5,000.",
    );
    expect(writes()).toEqual([]);
  });

  it("serverFieldErrorShowsOnTheField", async () => {
    const message = "A goal can't use your emergency fund or a debt.";
    stubFetch({
      "GET /api/v1/accounts": () => Response.json([savings]),
      "POST /api/v1/plan/goals": () =>
        Response.json(
          {
            title: "Bad request",
            status: 400,
            error: "validation_failed",
            errors: [{ field: "accountId", message }],
          },
          { status: 400 },
        ),
    });
    const onClose = vi.fn();
    render(
      withClient(<GoalDialog plan={plan} ladder={ladder} onClose={onClose} />),
    );

    await userEvent.type(screen.getByLabelText("Name"), "Trip to Japan");
    await userEvent.type(screen.getByLabelText("Target amount"), "5,000");
    await userEvent.selectOptions(
      await screen.findByLabelText(/Keep it in/),
      await screen.findByRole("option", { name: "Ally Savings · $1,200" }),
    );
    await userEvent.click(screen.getByRole("button", { name: "Add goal" }));

    expect(await screen.findByText(message)).toBeInTheDocument();
    expect(screen.getByLabelText(/Keep it in/)).toHaveAccessibleDescription(
      expect.stringContaining(message),
    );
    expect(writes()[0].body).toEqual({
      name: "Trip to Japan",
      targetAmount: "5000.00",
      accountId: "a1",
      afterRank: "gold",
    });
    expect(onClose).not.toHaveBeenCalled();
  });

  it("renamingAGoalWhoseAccountClosedKeepsItAndDoesNotResendIt", async () => {
    stubFetch({
      "GET /api/v1/accounts": () => Response.json([savings]),
      "PATCH /api/v1/plan/goals/g1": () => new Response(null, { status: 204 }),
    });
    const onClose = vi.fn();
    const linked = {
      ...goal("g1", "Trip to Japan"),
      accountId: "a9",
      accountName: "Old Savings",
    };
    render(
      withClient(
        <GoalDialog
          plan={plan}
          ladder={ladder}
          goal={{ step: linked, afterRank: "gold" }}
          onClose={onClose}
        />,
      ),
    );

    // The closed account isn't one you can pick, but it still shows as the current choice.
    const current = await screen.findByRole("option", {
      name: "Old Savings (no longer available)",
    });
    expect((current as HTMLOptionElement).selected).toBe(true);

    await userEvent.clear(screen.getByLabelText("Name"));
    await userEvent.type(screen.getByLabelText("Name"), "Trip to Kyoto");
    await userEvent.click(screen.getByRole("button", { name: "Save" }));

    await vi.waitFor(() => expect(onClose).toHaveBeenCalled());
    expect(writes()).toEqual([
      {
        method: "PATCH",
        path: "/api/v1/plan/goals/g1",
        body: { name: "Trip to Kyoto", targetAmount: "5000.00" },
      },
    ]);
  });
});

describe("GoalCard menu", () => {
  it("moveDownSendsTheNextPosition", async () => {
    stubFetch({
      "GET /api/v1/me": () =>
        Response.json({ timeZone: "America/Toronto", role: "member" }),
      "GET /api/v1/plan": () => Response.json(plan),
      "GET /api/v1/ranks": () => Response.json({ ladder }),
      "PUT /api/v1/plan/goals/g1/position": () =>
        new Response(null, { status: 204 }),
    });
    render(
      withClient(
        <PlanRoute
          plan={plan}
          context={{ currency: "USD", ladder }}
          onEditGoal={vi.fn()}
        />,
      ),
    );

    await userEvent.click(
      screen.getByRole("button", { name: "More for Trip to Japan" }),
    );
    await userEvent.click(
      within(screen.getByRole("menu")).getByRole("menuitem", {
        name: "Move down",
      }),
    );

    await vi.waitFor(() =>
      expect(writes()).toEqual([
        {
          method: "PUT",
          path: "/api/v1/plan/goals/g1/position",
          body: { afterRank: "gold", index: 1 },
        },
      ]),
    );
  });

  it("deleteConfirmClosesWithTheX", async () => {
    stubFetch({
      "GET /api/v1/me": () =>
        Response.json({ timeZone: "America/Toronto", role: "member" }),
      "GET /api/v1/plan": () => Response.json(plan),
      "GET /api/v1/ranks": () => Response.json({ ladder }),
    });
    render(
      withClient(
        <PlanRoute
          plan={plan}
          context={{ currency: "USD", ladder }}
          onEditGoal={vi.fn()}
        />,
      ),
    );
    await userEvent.click(
      screen.getByRole("button", { name: "More for Trip to Japan" }),
    );
    await userEvent.click(
      within(screen.getByRole("menu")).getByRole("menuitem", {
        name: "Delete",
      }),
    );

    const dialog = screen.getByRole("dialog");
    // Confirm dialogs: focus starts on the confirm button.
    expect(
      within(dialog).getByRole("button", { name: "Delete goal" }),
    ).toHaveFocus();
    expect(
      within(dialog).getByText(
        (_, el) => el?.tagName === "LI" && el.textContent === "Enter to delete",
      ),
    ).toBeInTheDocument();
    expect(
      within(dialog).queryByRole("button", { name: "Cancel" }),
    ).not.toBeInTheDocument();
    expect(
      within(dialog).getByRole("button", { name: "Delete goal" }),
    ).toBeInTheDocument();
    await userEvent.click(
      within(dialog).getByRole("button", { name: "Close" }),
    );
    expect(screen.queryByRole("dialog")).not.toBeInTheDocument();
  });
});

describe("GoalDialog close", () => {
  it("closesWithTheXAndHintsEnterToSave", async () => {
    stubFetch({ "GET /api/v1/accounts": () => Response.json([savings]) });
    const onClose = vi.fn();
    render(
      withClient(<GoalDialog plan={plan} ladder={ladder} onClose={onClose} />),
    );

    expect(
      screen.queryByRole("button", { name: "Cancel" }),
    ).not.toBeInTheDocument();
    expect(
      screen.getByText(
        (_, el) => el?.tagName === "LI" && el.textContent === "Enter to save",
      ),
    ).toBeInTheDocument();
    await userEvent.click(screen.getByRole("button", { name: "Close" }));
    expect(onClose).toHaveBeenCalledTimes(1);
  });
});
