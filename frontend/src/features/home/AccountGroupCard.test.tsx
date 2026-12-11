import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { MemoryRouter } from "react-router";
import { describe, expect, it, vi } from "vitest";
import { AddAccountContext } from "@/lib/add-account";
import { AccountGroupCard } from "@/features/home/AccountGroupCard";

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

    const debtOpen = renderCard("liabilities");
    await user.click(screen.getByRole("button", { name: "+ Add a liability" }));
    expect(debtOpen).toHaveBeenCalledWith("debt");
    expect(
      screen.queryByRole("link", { name: "+ Add a liability" }),
    ).not.toBeInTheDocument();
  });

  it("cashCardOpensOnCash", async () => {
    const user = userEvent.setup();

    const open = renderCard("cash");
    await user.click(
      screen.getByRole("button", { name: "+ Add a cash account" }),
    );
    expect(open).toHaveBeenCalledWith("cash");
    expect(
      screen.queryByRole("link", { name: "+ Add a cash account" }),
    ).not.toBeInTheDocument();
  });
});
