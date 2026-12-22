import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { render, screen } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { AccountsSummary } from "@/features/accounts/AccountsSummary";

function renderWith(groups: unknown[]) {
  vi.stubGlobal(
    "fetch",
    vi.fn(async () => Response.json({ total: "0", currency: "USD", groups })),
  );
  return render(
    <QueryClientProvider client={new QueryClient()}>
      <AccountsSummary />
    </QueryClientProvider>,
  );
}

afterEach(() => {
  vi.unstubAllGlobals();
});

describe("AccountsSummary", () => {
  it("keepsAGroupWhoseOnlyAccountsAreHidden", async () => {
    // The server's accountCount leaves hidden accounts out, but its total counts them.
    renderWith([
      { key: "property", total: "40000.00", accountCount: 0, accounts: [] },
      { key: "cash", total: "0", accountCount: 0, accounts: [] },
    ]);

    expect(await screen.findByText("Property & other")).toBeInTheDocument();
    expect(screen.getByText("$40,000")).toBeInTheDocument();
    expect(screen.queryByText("Cash")).not.toBeInTheDocument();
  });

  it("rendersNothingWhenNoGroupQualifies", async () => {
    const { container } = renderWith([
      { key: "cash", total: "0.00", accountCount: 0, accounts: [] },
    ]);

    await vi.waitFor(() => expect(fetch).toHaveBeenCalled());
    await new Promise((resolve) => setTimeout(resolve, 20));
    expect(container).toBeEmptyDOMElement();
  });
});
