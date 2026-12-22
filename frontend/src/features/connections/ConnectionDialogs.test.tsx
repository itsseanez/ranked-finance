import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import type { ReactNode } from "react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import type { Connection, LinkedConnection } from "@/features/connections/api";
import { DisconnectDialog } from "@/features/connections/DisconnectDialog";
import { ReviewLinkedAccountsDialog } from "@/features/connections/ReviewLinkedAccountsDialog";

const connection = {
  id: "c1",
  institutionName: "Chase",
} as Connection;

const linked = { connection, accounts: [], skipped: [] } as LinkedConnection;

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

describe("connection dialogs close with the X", () => {
  it.each([
    [
      "disconnect",
      (onClose: () => void) => (
        <DisconnectDialog connection={connection} onClose={onClose} />
      ),
    ],
    [
      "review linked accounts",
      (onClose: () => void) => (
        <ReviewLinkedAccountsDialog linked={linked} onClose={onClose} />
      ),
    ],
  ])("%s", async (_, dialog) => {
    const onClose = renderWith(dialog);

    expect(
      screen.queryByRole("button", { name: "Cancel" }),
    ).not.toBeInTheDocument();
    expect(
      screen.getByText(
        (_, el) => el?.tagName === "LI" && el.textContent === "Esc to close",
      ),
    ).toBeInTheDocument();
    await userEvent.click(screen.getByRole("button", { name: "Close" }));
    expect(onClose).toHaveBeenCalledTimes(1);
  });

  it("disconnectKeepsItsDestructiveButton", () => {
    renderWith((onClose) => (
      <DisconnectDialog connection={connection} onClose={onClose} />
    ));
    expect(
      screen.getByRole("button", { name: "Disconnect" }),
    ).toBeInTheDocument();
  });

  it("disconnectOpensOnTheXAndHintsEnterToDisconnect", () => {
    renderWith((onClose) => (
      <DisconnectDialog connection={connection} onClose={onClose} />
    ));
    // Enter on the "Keep" radio submits, so focus must not start there.
    expect(screen.getByRole("button", { name: "Close" })).toHaveFocus();
    expect(
      screen
        .getAllByRole("listitem")
        .filter((li) => li.querySelector("kbd"))
        .map((li) => li.textContent),
    ).toEqual(["Enter to disconnect", "Esc to close"]);
  });
});
