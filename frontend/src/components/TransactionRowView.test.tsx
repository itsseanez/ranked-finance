import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { render, screen } from "@testing-library/react";
import { MemoryRouter } from "react-router";
import { describe, expect, it } from "vitest";
import { TransactionRowView } from "@/components/TransactionRowView";
import type { TransactionRow } from "@/lib/categories";
import { meQueryKey } from "@/lib/me";

const categories = [
  {
    key: "food",
    name: "Food",
    categories: [{ key: "food.groceries", name: "Groceries" }],
  },
];

function renderRow(row: TransactionRow, role = "member") {
  const client = new QueryClient({
    defaultOptions: { queries: { enabled: false } },
  });
  client.setQueryData(meQueryKey, { id: "u1", role });
  render(
    <MemoryRouter>
      <QueryClientProvider client={client}>
        <TransactionRowView
          row={{ id: "t1", date: "2026-12-01", currency: "USD", ...row }}
          categories={categories}
          lastInGroup
          prompted={false}
          onChanged={() => {}}
          onDismiss={() => {}}
          onToggleSelect={() => {}}
        />
      </QueryClientProvider>
    </MemoryRouter>,
  );
}

describe("TransactionRowView", () => {
  it("aTransferToSomeonesPrivateAccountSaysSoWithoutNamingIt", () => {
    renderRow({
      description: "Transfer",
      amount: "-200.00",
      transferCounterpart: "private",
    });
    expect(screen.getByText("Moved to a private account")).toBeInTheDocument();
  });

  it("aTransferFromAPrivateAccountSaysWhereItCameFrom", () => {
    renderRow({
      description: "Transfer",
      amount: "200.00",
      transferCounterpart: "private",
    });
    expect(screen.getByText("From a private account")).toBeInTheDocument();
  });

  it("guestsSeeTheCategoryButCantChangeIt", () => {
    renderRow(
      {
        description: "Kroger",
        amount: "-50.00",
        categoryKey: "food.groceries",
      },
      "guest",
    );
    expect(screen.getByText("Groceries")).toBeInTheDocument();
    expect(
      screen.queryByRole("button", { name: /Category for Kroger/ }),
    ).not.toBeInTheDocument();
  });

  it("guestsSeeTagsButCantTagOrSelect", () => {
    const row = {
      description: "Kroger",
      amount: "-50.00",
      tags: [{ id: "g1", name: "Trip", color: "sky" }],
    };
    renderRow(row, "guest");
    expect(screen.getByRole("link", { name: "Open tag Trip" })).toHaveAttribute(
      "href",
      "/reports/tags/g1",
    );
    expect(screen.queryByRole("checkbox")).not.toBeInTheDocument();
    expect(screen.queryByRole("button")).not.toBeInTheDocument();
  });

  it("membersCanTagAndSelect", () => {
    renderRow({ description: "Kroger", amount: "-50.00" });
    expect(
      screen.getByRole("checkbox", { name: "Select Kroger" }),
    ).toBeInTheDocument();
    expect(
      screen.getByRole("button", { name: "Add tag to Kroger" }),
    ).toBeInTheDocument();
  });
});
