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
      ["Enter to delete", "Esc to close"],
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

// Like Sure's confirm dialogs: focus starts on the confirm button.
it("deleteAccountOpensWithFocusOnDelete", () => {
  renderWith((onClose) => (
    <DeleteAccountDialog account={account} onClose={onClose} />
  ));
  expect(screen.getByRole("button", { name: "Delete" })).toHaveFocus();
});

it("closeAccountOpensWithFocusOnMarkClosed", () => {
  renderWith((onClose) => (
    <CloseAccountDialog account={account} onClose={onClose} />
  ));
  expect(screen.getByRole("button", { name: "Mark closed" })).toHaveFocus();
});
