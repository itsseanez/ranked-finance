import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { EditAccountDialog } from "@/features/accounts/EditAccountDialog";
import type { Account } from "@/features/accounts/api";

let bodies: Record<string, unknown>[] = [];
let listed: Account[] = [];

const manual = (extra: Partial<Account>): Account => ({
  id: "a1",
  source: "manual",
  name: "Account",
  institutionName: "Fidelity",
  kind: "retirement",
  currency: "USD",
  balance: "100.00",
  updateReminder: "monthly",
  hidden: false,
  needsUpdate: false,
  canDelete: true,
  ...extra,
});

function renderDialog(account: Account) {
  render(
    <QueryClientProvider client={new QueryClient()}>
      <EditAccountDialog account={account} mode="details" onClose={vi.fn()} />
    </QueryClientProvider>,
  );
}

beforeEach(() => {
  bodies = [];
  listed = [];
  document.cookie = "XSRF-TOKEN=test-token";
  vi.stubGlobal(
    "fetch",
    vi.fn(async (_input: RequestInfo | URL, init: RequestInit = {}) => {
      if (init.method === "PATCH") bodies.push(JSON.parse(String(init.body)));
      return Response.json(init.method === "PATCH" ? {} : listed);
    }),
  );
});

afterEach(() => {
  vi.unstubAllGlobals();
  document.cookie = "XSRF-TOKEN=; expires=Thu, 01 Jan 1970 00:00:00 GMT";
});

const save = () =>
  userEvent.click(screen.getByRole("button", { name: "Save" }));

describe("EditAccountDialog (rank switches)", () => {
  it("aLinkedRetirementAccountShowsTheContributionField", () => {
    renderDialog(manual({ source: "provider" }));
    expect(
      screen.getByLabelText(
        /Monthly contribution from your paycheck or employer/,
      ),
    ).toBeInTheDocument();
  });

  it("zeroContributionClearsIt", async () => {
    renderDialog(manual({ monthlyContribution: "250.00" }));
    const field = screen.getByLabelText(/Monthly contribution/);
    await userEvent.clear(field);
    await userEvent.type(field, "0");
    await save();
    await vi.waitFor(() => expect(bodies).toHaveLength(1));
    expect(bodies[0].monthlyContribution).toBe("");
  });

  it("zeroContributionOnAnAccountWithNoneSendsNothing", async () => {
    renderDialog(manual({ monthlyContribution: undefined }));
    await userEvent.type(screen.getByLabelText(/Monthly contribution/), "0");
    await save();
    await vi.waitFor(() => expect(bodies).toHaveLength(1));
    expect(bodies[0]).not.toHaveProperty("monthlyContribution");
  });

  it("aRetirementAccountShowsTheRothCheckboxAndSendsRoth", async () => {
    renderDialog(manual({ taxTreatment: "pre_tax" }));
    const box = screen.getByLabelText("Roth (after-tax)");
    expect(box).not.toBeChecked();
    expect(box).toHaveAccessibleDescription(/counts at 85%/);
    await userEvent.click(box);
    await save();
    await vi.waitFor(() => expect(bodies).toHaveLength(1));
    expect(bodies[0].taxTreatment).toBe("roth");
  });

  it("aRothAccountIsCheckedAndUntickingSendsPreTax", async () => {
    renderDialog(manual({ taxTreatment: "roth" }));
    const box = screen.getByLabelText("Roth (after-tax)");
    expect(box).toBeChecked();
    await userEvent.click(box);
    await save();
    await vi.waitFor(() => expect(bodies).toHaveLength(1));
    expect(bodies[0].taxTreatment).toBe("pre_tax");
  });

  it("anUntouchedRothCheckboxSendsNoTaxTreatment", async () => {
    renderDialog(
      manual({ taxTreatment: "pre_tax", monthlyContribution: "100" }),
    );
    await userEvent.type(screen.getByLabelText(/Monthly contribution/), "5");
    await save();
    await vi.waitFor(() => expect(bodies).toHaveLength(1));
    expect(bodies[0]).not.toHaveProperty("taxTreatment");
  });

  it("onlyARetirementAccountHasTheRothCheckbox", () => {
    renderDialog(manual({ kind: "cash" }));
    expect(screen.queryByLabelText("Roth (after-tax)")).toBeNull();
  });

  it("unticksTheEmergencyFund", async () => {
    renderDialog(manual({ kind: "cash", emergencyFund: true }));
    await userEvent.click(screen.getByLabelText("This is my emergency fund"));
    await save();
    await vi.waitFor(() => expect(bodies).toHaveLength(1));
    expect(bodies[0].emergencyFund).toBe(false);
  });

  it("propertyCanBePrimaryResidence", async () => {
    renderDialog(manual({ kind: "property" }));
    await userEvent.click(screen.getByLabelText("Primary residence"));
    await save();
    await vi.waitFor(() => expect(bodies).toHaveLength(1));
    expect(bodies[0].primaryResidence).toBe(true);
  });

  it("unticksThePrimaryResidence", async () => {
    renderDialog(manual({ kind: "property", primaryResidence: true }));
    await userEvent.click(screen.getByLabelText("Primary residence"));
    await save();
    await vi.waitFor(() => expect(bodies).toHaveLength(1));
    expect(bodies[0].primaryResidence).toBe(false);
  });

  it("onlyPropertyHasThePrimaryResidenceCheckbox", () => {
    renderDialog(manual({ kind: "cash" }));
    expect(screen.queryByLabelText("Primary residence")).toBeNull();
  });

  it("linkedCardHintIsAlwaysThereAndDescribesTheCheckbox", () => {
    renderDialog(
      manual({
        source: "plaid",
        kind: "debt",
        debtType: "card",
        paysInFull: false,
      }),
    );
    const box = screen.getByLabelText("I pay this card in full every month");
    expect(box).toHaveAccessibleDescription(
      /Used only when your bank doesn't report your statements\./,
    );
  });

  it("propertyCanLinkALoan", async () => {
    listed = [
      manual({ id: "free", name: "Free loan", kind: "debt" }),
      manual({ id: "taken", name: "Taken loan", kind: "debt" }),
      manual({
        id: "other",
        name: "Other home",
        kind: "property",
        linkedLoanId: "taken",
      }),
      manual({
        id: "closed",
        name: "Closed loan",
        kind: "debt",
        closedOn: "2026-01-01",
      }),
    ];
    renderDialog(manual({ id: "home", kind: "property" }));
    const select = await screen.findByLabelText("Mortgage");
    await screen.findByRole("option", { name: "Free loan" });
    expect(screen.queryByRole("option", { name: "Taken loan" })).toBeNull();
    expect(screen.queryByRole("option", { name: "Closed loan" })).toBeNull();
    expect(screen.getByRole("option", { name: "Choose a loan" })).toBeTruthy();

    await userEvent.selectOptions(select, "free");
    await save();
    await vi.waitFor(() => expect(bodies).toHaveLength(1));
    expect(bodies[0].linkedLoanId).toBe("free");
  });

  it("aLoanLinkedOnlyByAClosedPropertyIsOffered", async () => {
    listed = [
      manual({ id: "loan", name: "Old loan", kind: "debt" }),
      manual({
        id: "sold",
        kind: "property",
        linkedLoanId: "loan",
        closedOn: "2026-01-01",
      }),
    ];
    renderDialog(manual({ id: "home", kind: "property" }));
    expect(
      await screen.findByRole("option", { name: "Old loan" }),
    ).toBeTruthy();
  });

  it("aCardIsNotOfferedAsAMortgage", async () => {
    listed = [
      manual({ id: "card", name: "Visa", kind: "debt", debtType: "card" }),
      manual({
        id: "loan",
        name: "Bank loan",
        kind: "debt",
        debtType: "mortgage",
      }),
    ];
    renderDialog(manual({ id: "home", kind: "property" }));
    await screen.findByRole("option", { name: "Bank loan" });
    expect(screen.queryByRole("option", { name: "Visa" })).toBeNull();
  });

  it("aPropertyWithALoanKeepsItAndSendsNothingUnlessChanged", async () => {
    listed = [manual({ id: "mine", name: "My loan", kind: "debt" })];
    renderDialog(
      manual({ id: "home", kind: "property", linkedLoanId: "mine" }),
    );
    await screen.findByRole("option", { name: "My loan" });
    expect(screen.queryByRole("option", { name: "Choose a loan" })).toBeNull();
    await save();
    await vi.waitFor(() => expect(bodies).toHaveLength(1));
    expect(bodies[0]).not.toHaveProperty("linkedLoanId");
  });

  it("aCashAccountHasNoMortgageSelect", () => {
    renderDialog(manual({ kind: "cash" }));
    expect(screen.queryByLabelText("Mortgage")).toBeNull();
  });
});
