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

  it("disconnectOpensOnDisconnectAndHintsEnterToDisconnect", () => {
    renderWith((onClose) => (
      <DisconnectDialog connection={connection} onClose={onClose} />
    ));
    // Confirm dialogs: focus starts on the confirm button.
    expect(screen.getByRole("button", { name: "Disconnect" })).toHaveFocus();
    expect(
      screen
        .getAllByRole("listitem")
        .filter((li) => li.querySelector("kbd"))
        .map((li) => li.textContent),
    ).toEqual(["Enter to disconnect", "Esc to close"]);
  });

  it("disconnectOffersDeleteAndListsTheAccounts", async () => {
    const calls: { url: string; method?: string }[] = [];
    vi.stubGlobal(
      "fetch",
      vi.fn(async (url: string, init?: RequestInit) => {
        calls.push({ url: String(url), method: init?.method });
        if (init?.method === "DELETE")
          return new Response(null, { status: 204 });
        return Response.json([
          { id: "a1", name: "Checking", connectionId: "c1" },
          { id: "a2", name: "Card", connectionId: "c1" },
          { id: "a3", name: "Other bank", connectionId: "c2" },
        ]);
      }),
    );
    document.cookie = "XSRF-TOKEN=test-token";
    const onClose = renderWith((close) => (
      <DisconnectDialog connection={connection} onClose={close} />
    ));

    expect(
      screen.getByRole("radio", {
        name: "Keep its accounts (they become hand-entered)",
      }),
    ).toBeChecked();
    expect(
      screen.getByRole("radio", { name: "Keep them and mark them closed" }),
    ).toBeInTheDocument();
    await userEvent.click(
      screen.getByRole("radio", { name: "Delete its accounts permanently" }),
    );
    expect(await screen.findByText("Checking")).toBeInTheDocument();
    expect(screen.getByText("Card")).toBeInTheDocument();
    expect(screen.queryByText("Other bank")).not.toBeInTheDocument();
    expect(screen.getByText(/This can't be undone\./)).toBeInTheDocument();

    await userEvent.click(screen.getByRole("button", { name: "Disconnect" }));
    await vi.waitFor(() => expect(onClose).toHaveBeenCalled());
    expect(calls.find((c) => c.method === "DELETE")?.url).toBe(
      "/api/v1/connections/c1?accounts=delete",
    );
  });

  it("reviewHasOnlyTheX", () => {
    renderWith((onClose) => (
      <ReviewLinkedAccountsDialog linked={linked} onClose={onClose} />
    ));
    expect(
      screen.queryByRole("button", { name: "Done" }),
    ).not.toBeInTheDocument();
  });
});
