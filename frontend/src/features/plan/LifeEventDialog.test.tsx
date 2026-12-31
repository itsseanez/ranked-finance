import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { GoalDialog } from "@/features/plan/GoalDialog";
import type { PlanStep, PlanView } from "@/lib/plan";
import type { RankView } from "@/lib/ranks";

const ladder: RankView[] = [
  { key: "silver", name: "Silver", state: "reached" },
  { key: "gold", name: "Gold", state: "in_progress" },
  { key: "platinum", name: "Platinum", state: "locked" },
];
const plan: PlanView = {
  currency: "USD",
  reached: ["silver"],
  income: "4800.00",
  expenses: "3200.00",
  freePerMonth: "1600.00",
  route: [],
};
const saved: PlanStep = {
  id: "g1",
  kind: "goal",
  action: "goal",
  name: "Our first place",
  target: "4000.00",
  targetDate: "2027-10-01",
  accountId: "a1",
  accountName: "Ally Savings",
  eventPreset: "move_out",
  monthlyCostChange: "1650.00",
  costChangeState: "upcoming",
};

let writes: { route: string; body: unknown }[] = [];
const user = userEvent.setup();

function show(goal?: PlanStep, over: Partial<PlanView> = {}, refuse?: object) {
  vi.stubGlobal(
    "fetch",
    vi.fn(async (path: string, init: RequestInit = {}) => {
      const method = init.method ?? "GET";
      if (method === "GET")
        return Response.json([
          { id: "a1", name: "Ally Savings", kind: "cash", balance: "1200.00" },
        ]);
      writes.push({
        route: `${method} ${path}`,
        body: JSON.parse(String(init.body)),
      });
      if (refuse) return Response.json(refuse, { status: 400 });
      return method === "POST"
        ? Response.json({ id: "g9" }, { status: 201 })
        : new Response(null, { status: 204 });
    }),
  );
  const onClose = vi.fn();
  render(
    <QueryClientProvider
      client={
        new QueryClient({ defaultOptions: { queries: { retry: false } } })
      }
    >
      <GoalDialog
        plan={{ ...plan, ...over }}
        ladder={ladder}
        goal={goal && { step: goal, afterRank: "gold" }}
        onClose={onClose}
      />
    </QueryClientProvider>,
  );
  return onClose;
}

const field = (name: string | RegExp) => screen.getByLabelText(name);
const pick = (name: string) => user.click(screen.getByRole("radio", { name }));
const retype = async (name: string | RegExp, value: string) => {
  await user.clear(field(name));
  if (value) await user.type(field(name), value);
};
const COST = /Expected monthly cost change/;
const add = () => user.click(screen.getByRole("button", { name: "Add goal" }));
const save = () => user.click(screen.getByRole("button", { name: "Save" }));

beforeEach(() => {
  writes = [];
  document.cookie = "XSRF-TOKEN=test-token";
});
afterEach(() => {
  vi.unstubAllGlobals();
  document.cookie = "XSRF-TOKEN=; expires=Thu, 01 Jan 1970 00:00:00 GMT";
});

describe("picking a preset", () => {
  it("fillsInTheFormAndSaysWhatItAssumed", async () => {
    const onClose = show();
    expect(screen.getByRole("radio", { name: "Custom goal" })).toBeChecked();
    await pick("Move out");
    expect(field("Name")).toHaveValue("Move out");
    expect(field("Target amount")).toHaveValue("4,500");
    expect(field(COST)).toHaveValue("1,650");
    expect(
      screen.getByRole("group", { name: "Life event preset" }),
    ).toHaveAccessibleDescription(
      /Assumes \$4,500 for a deposit.*\$1,650\/mo for rent and utilities/,
    );

    await user.type(field("Event date"), "2027-10-01");
    await add();
    await waitFor(() => expect(onClose).toHaveBeenCalled());
    expect(writes).toEqual([
      {
        route: "POST /api/v1/plan/goals",
        body: {
          name: "Move out",
          targetAmount: "4500.00",
          targetDate: "2027-10-01",
          afterRank: "gold",
          eventPreset: "move_out",
          monthlyCostChange: "1650.00",
        },
      },
    ]);
  });

  it("switchingKeepsTheDateAccountGapAndAnythingTyped", async () => {
    show();
    await pick("Move out");
    await user.type(field("Event date"), "2027-10-01");
    await screen.findByRole("option", { name: "Ally Savings · $1,200" });
    await user.selectOptions(field(/Keep it in/), "a1");
    await user.selectOptions(field("Where in your plan"), "platinum");
    await retype("Name", "Denver");
    await pick("Baby");

    expect(field("Name")).toHaveValue("Denver");
    expect(field("Target amount")).toHaveValue("3,500");
    expect(field(COST)).toHaveValue("1,200");
    expect(field("Event date")).toHaveValue("2027-10-01");
    expect(field(/Keep it in/)).toHaveValue("a1");
    expect(field("Where in your plan")).toHaveValue("platinum");

    await pick("Custom goal");
    expect(field("Target amount")).toHaveValue("");
    expect(field(COST)).toHaveValue("");
    expect(field("Target date (optional)")).toHaveValue("2027-10-01");
  });

  it("aPlainGoalSendsNothingAboutEvents", async () => {
    show();
    await pick("Baby");
    await pick("Custom goal");
    await user.type(field("Name"), "Trip");
    await user.type(field("Target amount"), "5,000");
    await add();
    await waitFor(() => expect(writes).toHaveLength(1));
    expect(writes[0].body).toEqual({
      name: "Trip",
      targetAmount: "5000.00",
      afterRank: "gold",
    });
  });
});

describe("a cost change with nothing to save for", () => {
  it("hidesTheAccountAndDoesNotSendIt", async () => {
    show();
    await user.type(field("Name"), "Daycare ends");
    await screen.findByRole("option", { name: "Ally Savings · $1,200" });
    await user.selectOptions(field(/Keep it in/), "a1");
    await user.type(field("Target amount"), "0");
    expect(screen.queryByLabelText(/Keep it in/)).not.toBeInTheDocument();
    await user.click(
      screen.getByRole("radio", { name: "Reduces spending (-)" }),
    );
    await user.type(field(COST), "1,200");
    await user.type(field("Event date"), "2027-09-01");
    await add();
    await waitFor(() => expect(writes).toHaveLength(1));
    expect(writes[0].body).toEqual({
      name: "Daycare ends",
      targetAmount: "0.00",
      targetDate: "2027-09-01",
      afterRank: "gold",
      eventPreset: "custom",
      monthlyCostChange: "-1200.00",
    });
  });

  it("needsAChangeAndADate", async () => {
    show();
    await user.type(field("Name"), "Daycare ends");
    await user.type(field("Target amount"), "0");
    await add();
    expect(field("Target amount")).toHaveAccessibleDescription(
      "Enter an amount above zero, or a monthly cost change.",
    );
    expect(field("Target amount")).toHaveFocus();

    await user.type(field(COST), "1200");
    await add();
    expect(field("Event date")).toHaveAccessibleDescription(
      "Enter the date the monthly cost changes.",
    );
    expect(field("Event date")).toHaveFocus();
    expect(writes).toEqual([]);
  });

  it("refusesAMinusOrWords", async () => {
    show();
    await user.type(field("Name"), "Daycare ends");
    await user.type(field("Target amount"), "100");
    await user.type(field(COST), "-1200");
    await add();
    expect(field(COST)).toHaveAccessibleDescription(
      /Leave out the minus sign and choose Reduces instead\./,
    );
    await retype(COST, "lots");
    await add();
    expect(field(COST)).toHaveAccessibleDescription(
      /Enter an amount, like 1,650\./,
    );
    expect(writes).toEqual([]);
  });
});

describe("After this event", () => {
  const impact = () =>
    screen.queryByRole("region", { name: "After this event" });

  it("followsTheAmountAndItsDirection", async () => {
    show();
    expect(impact()).not.toBeInTheDocument();
    await user.type(field(COST), "600");
    expect(impact()).toHaveTextContent(/from \$3,200\s*to \$3,800\/mo/);
    expect(impact()).toHaveTextContent(/from \$1,600\s*to \$1,000\/mo/);
    await user.click(
      screen.getByRole("radio", { name: "Reduces spending (-)" }),
    );
    expect(impact()).toHaveTextContent(/from \$3,200\s*to \$2,600\/mo/);
    expect(impact()).toHaveTextContent(/from \$1,600\s*to \$2,200\/mo/);
    expect(impact()).not.toHaveTextContent(/nothing free/);
  });

  it("saysWhenNothingIsLeft", async () => {
    show();
    await user.type(field(COST), "1600");
    expect(impact()).toHaveTextContent(/nothing free for your plan/);
  });

  it("waitsForTheAverages", async () => {
    show(undefined, { income: undefined, expenses: undefined });
    await user.type(field(COST), "600");
    expect(impact()).not.toBeInTheDocument();
  });

  it("isNotShownForAChangeAlreadyInTheAverages", async () => {
    show({
      ...saved,
      targetDate: "2020-01-15",
      costChangeState: "retired",
      costChangeAutoRetiresOn: "2020-04-01",
    });
    expect(impact()).not.toBeInTheDocument();
    // Moving to another already auto-retired date keeps the preview hidden.
    await retype("Event date", "2020-06-15");
    expect(impact()).not.toBeInTheDocument();
    // A new date that hasn't auto-retired starts the estimate over.
    await retype("Event date", "2028-10-01");
    expect(impact()).toBeInTheDocument();
  });

  it("keepsPreviewHiddenWhenManuallyRetiredEventMovesToAnotherPastDate", async () => {
    show({
      ...saved,
      targetDate: "2020-01-15",
      costChangeState: "retired",
      costChangeRetiredOn: "2020-01-20",
    });
    expect(impact()).not.toBeInTheDocument();
    await retype("Event date", "2020-02-15");
    expect(impact()).not.toBeInTheDocument();
    await retype("Event date", "2028-10-01");
    expect(impact()).toBeInTheDocument();
  });
});

describe("editing a life event", () => {
  it("aRenameSendsNothingAboutTheEvent", async () => {
    show(saved);
    expect(field("Name")).toHaveFocus();
    expect(screen.getByRole("radio", { name: "Move out" })).toBeChecked();
    await retype("Name", "Denver");
    await save();
    await waitFor(() => expect(writes).toHaveLength(1));
    expect(writes[0]).toEqual({
      route: "PATCH /api/v1/plan/goals/g1",
      body: {
        name: "Denver",
        targetAmount: "4000.00",
        targetDate: "2027-10-01",
      },
    });
  });

  it("customKeepsTheSavedNumbersAndClearingTheChangeClearsThePreset", async () => {
    show(saved);
    await pick("Custom goal");
    expect(field("Name")).toHaveValue("Our first place");
    expect(field(COST)).toHaveValue("1,650");
    await retype(COST, "");
    await save();
    await waitFor(() => expect(writes).toHaveLength(1));
    expect(writes[0].body).toEqual({
      name: "Our first place",
      targetAmount: "4000.00",
      targetDate: "2027-10-01",
      clearEventPreset: true,
      monthlyCostChange: "0.00",
    });
  });

  it("customWithAChangeStaysALifeEvent", async () => {
    show(saved);
    await pick("Custom goal");
    await save();
    await waitFor(() => expect(writes).toHaveLength(1));
    expect(writes[0].body).toMatchObject({ eventPreset: "custom" });
    expect(writes[0].body).not.toHaveProperty("clearEventPreset");
  });

  it("clearingTheChangeOnASavedCustomEventClearsThePreset", async () => {
    show({ ...saved, eventPreset: "custom" });
    await retype(COST, "");
    await save();
    await waitFor(() => expect(writes).toHaveLength(1));
    expect(writes[0].body).toEqual({
      name: "Our first place",
      targetAmount: "4000.00",
      targetDate: "2027-10-01",
      clearEventPreset: true,
      monthlyCostChange: "0.00",
    });
  });

  it("nothingLeftToSaveClearsTheAccount", async () => {
    show(saved);
    await retype("Target amount", "0");
    await save();
    await waitFor(() => expect(writes).toHaveLength(1));
    expect(writes[0].body).toEqual({
      name: "Our first place",
      targetAmount: "0.00",
      targetDate: "2027-10-01",
      clearAccount: true,
    });
  });

  it("aPlainGoalHasNoPresetUntilOneIsPicked", async () => {
    show({
      ...saved,
      eventPreset: undefined,
      monthlyCostChange: undefined,
      costChangeState: undefined,
    });
    for (const radio of screen.getAllByRole("radio", {
      name: /goal|Move out|New car|Baby|Wedding|New job/,
    }))
      expect(radio).not.toBeChecked();
    await pick("Wedding");
    // Its own name and amount stay.
    expect(field("Name")).toHaveValue("Our first place");
    expect(field("Target amount")).toHaveValue("4,000");
    await save();
    await waitFor(() => expect(writes).toHaveLength(1));
    expect(writes[0].body).toEqual({
      name: "Our first place",
      targetAmount: "4000.00",
      targetDate: "2027-10-01",
      eventPreset: "wedding",
    });
  });
});

it("anErrorOnAFieldThatIsNotShownIsStillRead", async () => {
  const message = "A life event with nothing to save doesn't use an account.";
  const onClose = show(
    { ...saved, target: "0.00" },
    {},
    {
      title: "Bad request",
      status: 400,
      error: "validation_failed",
      errors: [{ field: "accountId", message }],
    },
  );
  await save();
  expect(await screen.findByRole("alert")).toHaveTextContent(message);
  expect(onClose).not.toHaveBeenCalled();
});
