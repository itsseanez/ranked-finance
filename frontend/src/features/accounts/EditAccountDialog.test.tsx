import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { EditAccountDialog } from "@/features/accounts/EditAccountDialog";
import type { Account } from "@/features/accounts/api";

let bodies: Record<string, unknown>[] = [];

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
  document.cookie = "XSRF-TOKEN=test-token";
  vi.stubGlobal(
    "fetch",
    vi.fn(async (_input: RequestInfo | URL, init: RequestInit = {}) => {
      if (init.method === "PATCH") bodies.push(JSON.parse(String(init.body)));
      return Response.json({});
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
});
