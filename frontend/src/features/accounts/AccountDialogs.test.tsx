import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import type { ReactNode } from "react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import type { Account } from "@/features/accounts/api";
import { CloseAccountDialog } from "@/features/accounts/CloseAccountDialog";
import { DeleteAccountDialog } from "@/features/accounts/DeleteAccountDialog";
import { EditAccountDialog } from "@/features/accounts/EditAccountDialog";

const account: Account = {
  id: "a1",
  source: "manual",
  name: "Savings",
  kind: "cash",
  currency: "USD",
  balance: "100.00",
  updateReminder: "monthly",
  hidden: false,
  needsUpdate: false,
  canDelete: true,
};

// The keys sit in <kbd> elements, so a hint's text spans several nodes.
const hints = () =>
  screen
    .getAllByRole("listitem")
    .filter((li) => li.querySelector("kbd"))
    .map((li) => li.textContent);

function renderWith(dialog: (onClose: () => void) => ReactNode) {
  const onClose = vi.fn();
  render(
    <QueryClientProvider client={new QueryClient()}>
      {dialog(onClose)}
    </QueryClientProvider>,
  );
  return onClose;
}

beforeEach(() => {
  vi.stubGlobal(
    "fetch",
    vi.fn(async () => Response.json([])),
  );
});

afterEach(() => vi.unstubAllGlobals());

describe("account dialogs close with the X", () => {
  it.each([
    [
      "edit",
      (onClose: () => void) => (
        <EditAccountDialog account={account} mode="details" onClose={onClose} />
      ),
      ["Enter to save", "Esc to close"],
    ],
    [
      "rename",
      (onClose: () => void) => (
        <EditAccountDialog account={account} mode="rename" onClose={onClose} />
      ),
      ["Enter to save", "Esc to close"],
    ],
    [
      "close account",
      (onClose: () => void) => (
        <CloseAccountDialog account={account} onClose={onClose} />
      ),
      ["Enter to mark closed", "Esc to close"],
    ],
    [
      "delete account",
      (onClose: () => void) => (
        <DeleteAccountDialog account={account} onClose={onClose} />
      ),
      ["Esc to close"],
    ],
  ])("%s", async (_, dialog, keys) => {
    const onClose = renderWith(dialog);

    expect(
      screen.queryByRole("button", { name: "Cancel" }),
    ).not.toBeInTheDocument();
    expect(hints()).toEqual(keys);
    await userEvent.click(screen.getByRole("button", { name: "Close" }));
    expect(onClose).toHaveBeenCalledTimes(1);
  });
});

// Confirm dialogs: focus starts on the confirm button.
it("deleteAccountOpensWithFocusOnTheNameField", () => {
  renderWith((onClose) => (
    <DeleteAccountDialog account={account} onClose={onClose} />
  ));
  expect(screen.getByLabelText(/Type .* to confirm/)).toHaveFocus();
});

describe("deleteAccountConfirm", () => {
  const confirm = () =>
    screen.getByRole("button", { name: "Delete permanently" });

  it.each([
    ["savings", false],
    ["Savings", true],
    ["  Savings  ", true],
    ["Savings ", true],
    ["SAVINGS", false],
    ["", false],
  ])("confirmStaysDisabledUntilTheNameMatches %j", async (typed, enabled) => {
    renderWith((onClose) => (
      <DeleteAccountDialog
        account={{ ...account, name: "Savings" }}
        onClose={onClose}
      />
    ));
    expect(confirm()).toBeDisabled();
    if (typed) await userEvent.type(screen.getByLabelText(/Type/), typed);
    if (enabled) expect(confirm()).toBeEnabled();
    else expect(confirm()).toBeDisabled();
  });

  it("namesWithAccentsAndEmojiMatchExactly", async () => {
    renderWith((onClose) => (
      <DeleteAccountDialog
        account={{ ...account, name: "Épargne 🏦" }}
        onClose={onClose}
      />
    ));
    await userEvent.type(screen.getByLabelText(/Type/), "Epargne 🏦");
    expect(confirm()).toBeDisabled();
    await userEvent.clear(screen.getByLabelText(/Type/));
    await userEvent.type(screen.getByLabelText(/Type/), "Épargne 🏦");
    expect(confirm()).toBeEnabled();
  });

  it("aDecomposedNameMatchesTheComposedTyping", async () => {
    // "E" plus a combining acute accent, as some systems store it; the keyboard types "É".
    renderWith((onClose) => (
      <DeleteAccountDialog
        account={{ ...account, name: "E\u0301pargne" }}
        onClose={onClose}
      />
    ));
    await userEvent.type(screen.getByLabelText(/Type/), "\u00C9pargne");
    expect(confirm()).toBeEnabled();
  });

  it("showsThePermanentCopyAndNoLinkedWarningForHandEntered", () => {
    renderWith((onClose) => (
      <DeleteAccountDialog
        account={{ ...account, name: "Savings" }}
        onClose={onClose}
      />
    ));
    expect(
      screen.getByText(
        /This permanently deletes Savings, its transactions, and its balance history\. Your net worth chart will no longer include it\. This can't be undone\. Your ranks are worked out again without it, so you lose any rank it earned you\. To keep those ranks, mark it closed instead\./,
      ),
    ).toBeInTheDocument();
    expect(screen.queryByText(/won't come back/)).not.toBeInTheDocument();
  });
});

it("closeAccountOpensWithFocusOnMarkClosed", () => {
  renderWith((onClose) => (
    <CloseAccountDialog account={account} onClose={onClose} />
  ));
  expect(screen.getByRole("button", { name: "Mark closed" })).toHaveFocus();
});
