import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { MemoryRouter } from "react-router";
import { describe, expect, it, vi } from "vitest";
import { AddAccountContext } from "@/lib/add-account";
import { AccountGroupCard } from "@/features/accounts/AccountGroupCard";

function renderCard(key: string) {
  const open = vi.fn();
  render(
    <MemoryRouter>
      <AddAccountContext.Provider value={open}>
        <AccountGroupCard
          group={{ key, accounts: [], accountCount: 0, total: "0" }}
          currency="USD"
        />
      </AddAccountContext.Provider>
    </MemoryRouter>,
  );
  return open;
}

describe("AccountGroupCard", () => {
  it("cardLinkOpensThePopUpOnItsKind", async () => {
    const user = userEvent.setup();

    const cardOpen = renderCard("credit_cards");
    await user.click(screen.getByRole("button", { name: "Add a credit card" }));
    expect(cardOpen).toHaveBeenCalledWith("debt", { liability: "card" });
    expect(
      screen.queryByRole("link", { name: "Add a credit card" }),
    ).not.toBeInTheDocument();
  });

  it("loansCardOpensOnDebt", async () => {
    const user = userEvent.setup();

    const loanOpen = renderCard("loans");
    await user.click(screen.getByRole("button", { name: "Add a loan" }));
    expect(loanOpen).toHaveBeenCalledWith("debt", { liability: "loan" });
  });

  it("cashCardOpensOnCash", async () => {
    const user = userEvent.setup();

    const open = renderCard("cash");
    await user.click(
      screen.getByRole("button", { name: "Add a cash account" }),
    );
    expect(open).toHaveBeenCalledWith("cash");
    expect(
      screen.queryByRole("link", { name: "Add a cash account" }),
    ).not.toBeInTheDocument();
  });
});
