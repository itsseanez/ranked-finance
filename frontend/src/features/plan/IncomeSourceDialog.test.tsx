import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import type { ComponentProps } from "react";
import { MemoryRouter } from "react-router";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { IncomeSourceDialog } from "@/features/plan/IncomeSourceDialog";
import type { IncomeProposal, IncomeSource } from "@/lib/plan";

const SOURCES = "/api/v1/plan/income-sources";
type Sent = { method: string; path: string; body: unknown };

/** The dialog over a fake API that accepts every write, unless `refuse` answers it. */
function renderDialog(
  props: Partial<ComponentProps<typeof IncomeSourceDialog>> = {},
  { refuse, people = 1 }: { refuse?: () => Response; people?: number } = {},
) {
  const sent: Sent[] = [];
  const onClose = vi.fn();
  vi.stubGlobal(
    "fetch",
    vi.fn(async (path: string, init?: RequestInit) => {
      const method = init?.method ?? "GET";
      if (method !== "GET") {
        sent.push({ method, path, body: JSON.parse(String(init?.body)) });
        return (
          refuse?.() ??
          (method === "POST"
            ? Response.json({ id: "s9" })
            : new Response(null, { status: 204 }))
        );
      }
      if (path === "/api/v1/accounts")
        return Response.json([
          { id: "a1", name: "Checking", kind: "cash", visibility: "shared" },
          { id: "a2", name: "Visa", kind: "debt", visibility: "shared" },
          { id: "a3", name: "Mine", kind: "cash", visibility: "private" },
        ]);
      if (path === "/api/v1/household")
        return Response.json({
          people: [
            { id: "u1", displayName: "Alex" },
            { id: "u2", displayName: "Sam" },
          ].slice(0, people),
        });
      throw new Error(`Unexpected fetch: ${method} ${path}`);
    }),
  );
  render(
    <MemoryRouter>
      <QueryClientProvider
        client={
          new QueryClient({ defaultOptions: { queries: { retry: false } } })
        }
      >
        <IncomeSourceDialog currency="USD" onClose={onClose} {...props} />
      </QueryClientProvider>
    </MemoryRouter>,
  );
  return { sent, onClose };
}

const field = (name: string | RegExp) => screen.getByLabelText(name);
const pick = (name: string) =>
  userEvent.click(screen.getByRole("radio", { name }));
const submit = (name = "Add source") =>
  userEvent.click(screen.getByRole("button", { name }));

beforeEach(() => {
  document.cookie = "XSRF-TOKEN=test-token";
});
afterEach(() => vi.unstubAllGlobals());

describe("IncomeSourceDialog", () => {
  it("nameAndAPositiveAmountAreRequired", async () => {
    const { sent } = renderDialog();
    await userEvent.type(field("Pay per paycheck"), "0");
    await submit();

    expect(field("Name")).toHaveAccessibleDescription("Enter a name.");
    expect(field("Name")).toHaveFocus();
    expect(field("Pay per paycheck")).toHaveAccessibleDescription(
      expect.stringContaining("Enter an amount above zero"),
    );
    expect(sent).toEqual([]);
  });

  it("theLowEndCannotPassTheHighEndAndBothAreNeeded", async () => {
    const { sent } = renderDialog();
    await pick("Tips");
    await userEvent.type(field("Name"), "Bar");
    await userEvent.type(field("Pay per paycheck"), "600");
    await userEvent.type(field("Typical low"), "980");
    await submit();
    expect(field("Typical high")).toHaveAccessibleDescription(
      "Enter both ends, or leave both blank.",
    );

    await userEvent.type(field("Typical high"), "520");
    await submit();
    expect(field("Typical low")).toHaveAccessibleDescription(
      "The low end can't be above the high end.",
    );
    expect(sent).toEqual([]);
  });

  it("theSteadyPayFollowsTheAmountAndSchedule", async () => {
    renderDialog();
    expect(screen.getByText(/Enter an amount to see/)).toBeInTheDocument();

    await userEvent.type(field("Pay per paycheck"), "4,600");
    // Every 2 weeks counts 2 paychecks a month, not 26 a year.
    expect(screen.getByText("$9,200")).toBeInTheDocument();
    expect(screen.getByText("2 paychecks/mo × $4,600")).toBeInTheDocument();
    expect(screen.getByText(/3rd paycheck count as extra/)).toBeInTheDocument();

    await pick("Weekly");
    expect(screen.getByText("$18,400")).toBeInTheDocument();
    await pick("Twice a month");
    expect(screen.getByText("$9,200")).toBeInTheDocument();
    await pick("Monthly");
    expect(screen.getByText("1 paycheck/mo × $4,600")).toBeInTheDocument();
  });

  it.each(["Hourly", "Tips"])("%sShowsShiftPayWithAnEstimate", async (type) => {
    renderDialog();
    await pick(type);
    await userEvent.type(field("Pay per paycheck"), "1,800");
    expect(field("Typical extra shift pay")).toHaveAttribute(
      "placeholder",
      "180",
    );
    expect(field("Typical low")).toBeInTheDocument();
  });

  it("perDiemHidesExtraShiftFieldsAndClearsSavedAmount", async () => {
    const { sent, onClose } = renderDialog({
      source: {
        id: "s1",
        name: "Clinic",
        type: "hourly",
        schedule: "biweekly",
        plannedAmount: "900.00",
        extraShiftAmount: "200.00",
        active: true,
      },
    });
    expect(field("Typical extra shift pay")).toHaveValue("200");
    await pick("Per diem");
    expect(
      screen.queryByLabelText("Typical extra shift pay"),
    ).not.toBeInTheDocument();
    expect(
      screen.queryByLabelText("Typical extra gig / session pay"),
    ).not.toBeInTheDocument();
    expect(
      screen.queryByRole("button", { name: /Add .*shift pay/ }),
    ).not.toBeInTheDocument();
    expect(field("Typical low")).toBeInTheDocument();

    await submit("Save");
    await vi.waitFor(() => expect(onClose).toHaveBeenCalled());
    expect(sent).toEqual([
      {
        method: "PATCH",
        path: `${SOURCES}/s1`,
        body: {
          name: "Clinic",
          type: "per_diem",
          schedule: "biweekly",
          plannedAmount: "900.00",
          clearExtraShiftAmount: true,
        },
      },
    ]);
  });

  it("gigWorkShowsOptInSessionPayWithoutAnEstimate", async () => {
    const { sent, onClose } = renderDialog();
    await pick("Gig work");
    await userEvent.type(field("Name"), "Rideshare");
    await userEvent.type(field("Pay per paycheck"), "1,800");
    const session = field("Typical extra gig / session pay");
    expect(session).not.toHaveAttribute("placeholder");
    expect(
      screen.getByText(/What one extra gig or session brings/),
    ).toBeInTheDocument();
    expect(field("Typical low")).toBeInTheDocument();

    await submit();
    await vi.waitFor(() => expect(onClose).toHaveBeenCalled());
    expect(sent[0]).toEqual({
      method: "POST",
      path: SOURCES,
      body: {
        name: "Rideshare",
        type: "gig",
        schedule: "biweekly",
        plannedAmount: "1800.00",
      },
    });
  });

  it("gigWorkSavesEnteredSessionPay", async () => {
    const { sent, onClose } = renderDialog();
    await pick("Gig work");
    await userEvent.type(field("Name"), "Rideshare");
    await userEvent.type(field("Pay per paycheck"), "500");
    await userEvent.type(field("Typical extra gig / session pay"), "95");

    await submit();
    await vi.waitFor(() => expect(onClose).toHaveBeenCalled());
    expect(sent[0]).toEqual({
      method: "POST",
      path: SOURCES,
      body: {
        name: "Rideshare",
        type: "gig",
        schedule: "biweekly",
        plannedAmount: "500.00",
        extraShiftAmount: "95.00",
      },
    });
  });

  it("salaryKeepsRangeAndShiftPayBehindAButton", async () => {
    renderDialog();
    expect(
      screen.queryByLabelText("Typical extra shift pay"),
    ).not.toBeInTheDocument();
    expect(screen.queryByLabelText("Typical low")).not.toBeInTheDocument();

    await userEvent.click(
      screen.getByRole("button", {
        name: "Add a pay range or extra shift pay",
      }),
    );
    expect(field("Typical extra shift pay")).toBeInTheDocument();
    expect(field("Typical low")).toBeInTheDocument();
  });

  it("whatIsTypedStaysInSightWhenTheTypeChanges", async () => {
    renderDialog();
    await pick("Hourly");
    await userEvent.type(field("Typical extra shift pay"), "180");
    await pick("Salary");
    await userEvent.clear(field("Typical extra shift pay"));
    expect(field("Typical extra shift pay")).toHaveValue("");
  });

  it("aServerFieldErrorShowsOnItsField", async () => {
    const message = "An income source can't use a private account.";
    const { onClose } = renderDialog(
      {},
      {
        refuse: () =>
          Response.json(
            {
              status: 400,
              error: "validation_failed",
              errors: [{ field: "accountId", message }],
            },
            { status: 400 },
          ),
      },
    );
    await userEvent.type(field("Name"), "Main job");
    await userEvent.type(field("Pay per paycheck"), "2300");
    await submit();

    expect(await screen.findByText(message)).toBeInTheDocument();
    expect(field(/Deposited to/)).toHaveAccessibleDescription(message);
    expect(onClose).not.toHaveBeenCalled();
  });

  it("confirmingASuggestionSendsItsMerchantKey", async () => {
    const proposal: IncomeProposal = {
      matchKey: "a1:MERCY HOSPITAL",
      merchantKey: "MERCY HOSPITAL",
      suggestedName: "Mercy Hospital",
      accountId: "a1",
      accountName: "Checking",
      type: "hourly",
      schedule: "biweekly",
      suggestedPlannedAmount: "1800.50",
      averageAmount: "2000.00",
      rangeLow: "1500.00",
      rangeHigh: "2600.00",
      depositCount: 8,
      lastDepositDate: "2026-12-18",
    };
    const { sent, onClose } = renderDialog({ proposal }, { people: 2 });
    await userEvent.selectOptions(await screen.findByLabelText(/Whose/), "Sam");
    await submit("Confirm source");

    await vi.waitFor(() => expect(onClose).toHaveBeenCalled());
    expect(sent).toEqual([
      {
        method: "POST",
        path: SOURCES,
        body: {
          name: "Mercy Hospital",
          type: "hourly",
          schedule: "biweekly",
          plannedAmount: "1800.50",
          rangeLow: "1500.00",
          rangeHigh: "2600.00",
          accountId: "a1",
          earnerUserId: "u2",
          matchMerchantKey: "MERCY HOSPITAL",
        },
      },
    ]);
  });

  it("salaryProposalWithMinorJitterLeavesRangeAndShiftHidden", async () => {
    const proposal: IncomeProposal = {
      matchKey: "a1:ACME",
      merchantKey: "ACME",
      suggestedName: "Acme Corp",
      accountId: "a1",
      accountName: "Checking",
      type: "salary",
      schedule: "biweekly",
      suggestedPlannedAmount: "4600.00",
      averageAmount: "4605.00",
      rangeLow: "4600.00",
      rangeHigh: "4610.00",
      depositCount: 6,
      lastDepositDate: "2026-12-18",
    };
    const { sent, onClose } = renderDialog({ proposal });
    expect(screen.queryByLabelText("Typical low")).not.toBeInTheDocument();
    expect(screen.queryByLabelText("Typical high")).not.toBeInTheDocument();
    expect(
      screen.queryByLabelText("Typical extra shift pay"),
    ).not.toBeInTheDocument();

    await submit("Confirm source");
    await vi.waitFor(() => expect(onClose).toHaveBeenCalled());
    expect(sent).toEqual([
      {
        method: "POST",
        path: SOURCES,
        body: {
          name: "Acme Corp",
          type: "salary",
          schedule: "biweekly",
          plannedAmount: "4600.00",
          accountId: "a1",
          matchMerchantKey: "ACME",
        },
      },
    ]);
  });

  it("onlySharedAccountsThatAreNotDebtsAreOffered", async () => {
    renderDialog();
    await screen.findByRole("option", { name: "Checking" });
    expect(
      screen.queryByRole("option", { name: "Visa" }),
    ).not.toBeInTheDocument();
    expect(
      screen.queryByRole("option", { name: "Mine" }),
    ).not.toBeInTheDocument();
    // Alone in the household, there is no one to choose between.
    expect(screen.queryByLabelText(/Whose/)).not.toBeInTheDocument();
  });

  it("emptiedFieldsAreClearedAndAClosedAccountIsNotResent", async () => {
    const source: IncomeSource = {
      id: "s1",
      name: "Bar",
      type: "tips",
      schedule: "weekly",
      plannedAmount: "600.00",
      rangeLow: "520.00",
      rangeHigh: "980.00",
      extraShiftAmount: "150.00",
      accountId: "a9",
      accountName: "Old Checking",
      active: true,
    };
    const { sent, onClose } = renderDialog({ source });
    await screen.findByRole("option", {
      name: "Old Checking (no longer available)",
    });
    await userEvent.clear(field("Typical low"));
    await userEvent.clear(field("Typical high"));
    await userEvent.clear(field("Typical extra shift pay"));
    await submit("Save");

    await vi.waitFor(() => expect(onClose).toHaveBeenCalled());
    expect(sent).toEqual([
      {
        method: "PATCH",
        path: `${SOURCES}/s1`,
        body: {
          name: "Bar",
          type: "tips",
          schedule: "weekly",
          plannedAmount: "600.00",
          clearRange: true,
          clearExtraShiftAmount: true,
        },
      },
    ]);
  });
});
