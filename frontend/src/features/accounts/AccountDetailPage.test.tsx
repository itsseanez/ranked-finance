import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { createMemoryRouter, RouterProvider } from "react-router";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import type { Account } from "@/features/accounts/api";
import { AccountDetailPage } from "@/features/accounts/AccountDetailPage";

const baseAccount: Account = {
  id: "a1",
  source: "manual",
  name: "Roth IRA",
  kind: "retirement",
  currency: "USD",
  balance: "8950.00",
  balanceAsOf: "2026-11-28",
  updateReminder: "monthly",
  hidden: false,
  needsUpdate: false,
  canDelete: true,
};

function renderAt(
  entries: string[],
  account?: Partial<Account>,
  me: Record<string, unknown> = { id: "u1", role: "member" },
  transactions?: (url: string) => Response,
) {
  // Without an account, nothing loads: Back is on the loading screen too, and that's all most
  // tests need. With one, its own request answers and the rest return empty. After a DELETE the
  // account is gone, as on the server: its own request answers 404.
  let deleted = false;
  vi.stubGlobal(
    "fetch",
    vi.fn((input: string, init?: RequestInit) => {
      if (!account) return new Promise(() => {});
      if (init?.method === "DELETE") {
        deleted = true;
        return Promise.resolve(new Response(null, { status: 204 }));
      }
      if (String(input) === "/api/v1/me")
        return Promise.resolve(Response.json(me));
      if (String(input).endsWith("/api/v1/accounts/a2"))
        return Promise.resolve(
          Response.json({
            ...baseAccount,
            ...account,
            id: "a2",
            name: "Savings",
          }),
        );
      if (String(input).endsWith("/api/v1/accounts/a1"))
        return Promise.resolve(
          deleted
            ? Response.json(
                {
                  type: "about:blank",
                  title: "Not Found",
                  status: 404,
                  detail: "Account not found.",
                  error: "not_found",
                },
                {
                  status: 404,
                  headers: { "content-type": "application/problem+json" },
                },
              )
            : Response.json({ ...baseAccount, ...account }),
        );
      if (["/api/v1/categories", "/api/v1/tags"].includes(String(input)))
        return Promise.resolve(Response.json([]));
      if (transactions && String(input).includes("/transactions"))
        return Promise.resolve(transactions(String(input)));
      return Promise.resolve(Response.json({}));
    }),
  );
  const router = createMemoryRouter(
    [
      { path: "/", element: <p>Home page</p> },
      { path: "/settings/accounts", element: <p>Settings accounts</p> },
      { path: "/ranks", element: <p>Ranks page</p> },
      { path: "/accounts/:id", element: <AccountDetailPage /> },
    ],
    { initialEntries: entries, initialIndex: entries.length - 1 },
  );
  render(
    <QueryClientProvider client={new QueryClient()}>
      <RouterProvider router={router} />
    </QueryClientProvider>,
  );
  return router;
}

// The virtualizer scrolls the window to an opened row; jsdom has no layout to scroll.
beforeEach(() => {
  vi.spyOn(window, "scrollTo").mockImplementation(() => {});
});

afterEach(() => {
  vi.restoreAllMocks();
  vi.unstubAllGlobals();
});

describe("AccountDetailPage", () => {
  it("backReturnsToThePreviousPage", async () => {
    renderAt(["/ranks", "/accounts/a1"]);

    await userEvent.click(screen.getByRole("link", { name: "Back" }));

    expect(await screen.findByText("Ranks page")).toBeInTheDocument();
  });

  it("backWithNoPreviousPageGoesHome", async () => {
    renderAt(["/accounts/a1"]);

    await userEvent.click(screen.getByRole("link", { name: "Back" }));

    expect(await screen.findByText("Home page")).toBeInTheDocument();
  });

  it("detailHasTheAccountMenu", async () => {
    renderAt(["/accounts/a1"], {});

    await userEvent.click(
      await screen.findByRole("button", { name: "More actions for Roth IRA" }),
    );

    expect(
      await screen.findByRole("menuitem", { name: "Rename" }),
    ).toBeInTheDocument();
  });

  it("manualAccountShowsTheBalanceField", async () => {
    renderAt(["/accounts/a1"], {});

    expect(await screen.findByLabelText(/Balance today/)).toBeInTheDocument();
  });

  it("duplicateQuestionIsOnDetail", async () => {
    renderAt(["/accounts/a1"], {
      source: "provider",
      possibleDuplicate: { id: "m1", name: "Old Roth" },
    });

    expect(
      await screen.findByText("Is this the same as Old Roth?"),
    ).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Yes" })).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "No" })).toBeInTheDocument();
  });

  it("duplicateNoteHasNoLinkAndTheAnswerIsOnThePage", async () => {
    renderAt(["/accounts/a1"], {
      source: "provider",
      inNetWorth: false,
      notCountedReason: "duplicate",
      possibleDuplicate: { id: "m1", name: "Old Roth" },
    });

    const note = await screen.findByText(/Not in net worth until you answer/);
    expect(note).toHaveTextContent("Answer the question above.");
    expect(within(note).queryByRole("link")).not.toBeInTheDocument();
    expect(screen.getByRole("button", { name: "Yes" })).toBeInTheDocument();
    expect(screen.getByRole("button", { name: "No" })).toBeInTheDocument();
  });

  it("noAccountSettingsLink", async () => {
    renderAt(["/accounts/a1"], {});
    await screen.findByRole("button", { name: "More actions for Roth IRA" });

    expect(
      screen
        .queryAllByRole("link")
        .filter((l) =>
          l.getAttribute("href")?.startsWith("/accounts?account="),
        ),
    ).toHaveLength(0);
  });

  it("deletingFromDetailLandsOnSettingsAccounts", async () => {
    document.cookie = "XSRF-TOKEN=test-token";
    renderAt(["/accounts/a1"], {});

    await userEvent.click(
      await screen.findByRole("button", { name: "More actions for Roth IRA" }),
    );
    await userEvent.click(
      await screen.findByRole("menuitem", { name: "Delete" }),
    );
    const dialog = await screen.findByRole("dialog");
    await userEvent.type(within(dialog).getByLabelText(/Type/), "Roth IRA");
    await userEvent.click(
      within(dialog).getByRole("button", { name: "Delete permanently" }),
    );

    expect(await screen.findByText("Settings accounts")).toBeInTheDocument();
  });

  it("closedAccountOffersReopenInTheMenu", async () => {
    renderAt(["/accounts/a1"], { closedOn: "2026-10-01" });

    await userEvent.click(
      await screen.findByRole("button", { name: "More actions for Roth IRA" }),
    );

    expect(
      await screen.findByRole("menuitem", { name: "Reopen" }),
    ).toBeInTheDocument();
  });

  it("hiddenAccountOffersShow", async () => {
    renderAt(["/accounts/a1"], { hidden: true });

    expect(
      await screen.findByRole("button", { name: "Unhide Roth IRA" }),
    ).toBeInTheDocument();
  });

  it("deleteIsInTheMenuForALinkedAccount", async () => {
    renderAt(["/accounts/a1"], {
      source: "provider",
      institutionName: "Chase",
    });
    await userEvent.click(
      await screen.findByRole("button", { name: "More actions for Roth IRA" }),
    );
    expect(
      await screen.findByRole("menuitem", { name: "Delete" }),
    ).toBeInTheDocument();
  });

  it("deleteIsInTheMenuEvenWhenCanDeleteIsFalse", async () => {
    renderAt(["/accounts/a1"], { canDelete: false });
    await userEvent.click(
      await screen.findByRole("button", { name: "More actions for Roth IRA" }),
    );
    expect(
      await screen.findByRole("menuitem", { name: "Delete" }),
    ).toBeInTheDocument();
  });

  it("linkedAccountWarnsItWontComeBack", async () => {
    renderAt(["/accounts/a1"], {
      source: "provider",
      institutionName: "Chase",
    });
    await userEvent.click(
      await screen.findByRole("button", { name: "More actions for Roth IRA" }),
    );
    await userEvent.click(
      await screen.findByRole("menuitem", { name: "Delete" }),
    );
    const dialog = await screen.findByRole("dialog");
    expect(
      within(dialog).getByText(/It won't come back when Chase syncs\./),
    ).toBeInTheDocument();
  });

  it("guestsSeeTheAccountButNothingThatChangesIt", async () => {
    renderAt(["/accounts/a1"], {}, { id: "u2", role: "guest" });

    expect(
      await screen.findByRole("heading", { name: "Roth IRA" }),
    ).toBeInTheDocument();
    // Give the role time to arrive; the controls must still be absent, not just late.
    await screen.findByText("Entered by hand");
    await new Promise((resolve) => setTimeout(resolve, 0));
    expect(
      screen.queryByRole("button", { name: "More actions for Roth IRA" }),
    ).not.toBeInTheDocument();
    expect(screen.queryByLabelText("Balance today")).not.toBeInTheDocument();
  });

  it("theOwnerCanMakeTheirAccountPrivateOrMoveIt", async () => {
    renderAt(
      ["/accounts/a1"],
      { ownedByYou: true, visibility: "shared" },
      {
        id: "u1",
        role: "member",
        household: { id: "h1", name: "Home" },
        households: [
          { id: "h1", name: "Home", role: "member" },
          { id: "h2", name: "Parents", role: "admin" },
          { id: "h3", name: "Friends", role: "guest" },
        ],
      },
    );

    await userEvent.click(
      await screen.findByRole("button", { name: "More actions for Roth IRA" }),
    );

    expect(
      await screen.findByRole("menuitem", { name: "Make private" }),
    ).toBeInTheDocument();
    await userEvent.click(
      screen.getByRole("menuitem", { name: "Move to another household…" }),
    );
    const dialog = await screen.findByRole("dialog");
    // Only households where they're an admin or member, and never this one.
    expect(
      within(dialog)
        .getAllByRole("option")
        .map((o) => o.textContent),
    ).toEqual(["Parents"]);
  });

  it("someoneElsesSharedAccountShowsWhoAddedItAndNoVisibilityChoice", async () => {
    renderAt(["/accounts/a1"], {
      ownedByYou: false,
      visibility: "shared",
      owner: { id: "u9", displayName: "Alex", formerMember: false },
      addedBy: { id: "u8", displayName: "Sam", formerMember: false },
    });

    expect(await screen.findByText("Added by Sam")).toBeInTheDocument();
    await userEvent.click(
      await screen.findByRole("button", { name: "More actions for Roth IRA" }),
    );
    await screen.findByRole("menuitem", { name: "Rename" });
    expect(
      screen.queryByRole("menuitem", { name: "Make private" }),
    ).not.toBeInTheDocument();
  });

  describe("opening a purchase from the command bar", () => {
    const page = {
      items: [
        {
          id: "t1",
          date: "2026-11-20",
          merchant: "Corner Cafe",
          amount: "-4.50",
          currency: "USD",
        },
        {
          id: "t2",
          date: "2026-11-19",
          merchant: "Hardware Store",
          amount: "-31.00",
          currency: "USD",
        },
      ],
      months: [],
    };

    it("openingWithTxLoadsAroundThatRowAndHighlightsIt", async () => {
      const urls: string[] = [];
      const router = renderAt(["/accounts/a1?tx=t2"], {}, undefined, (url) => {
        urls.push(url);
        return Response.json(page);
      });

      const row = (await screen.findByText("Hardware Store")).closest(
        "[aria-current]",
      );
      expect(row).toHaveAttribute("aria-current", "true");
      expect(urls.some((u) => u.includes("around=t2"))).toBe(true);
      expect(
        screen.getByText("Corner Cafe").closest("[aria-current]"),
      ).toBeNull();
      // The id is spent: it leaves the address so a reload or Back doesn't repeat it.
      expect(router.state.location.search).toBe("");
    });

    it("unknownTxShowsTheListWithoutError", async () => {
      renderAt(["/accounts/a1?tx=nope"], {}, undefined, (url) =>
        url.includes("around=")
          ? Response.json(
              {
                type: "about:blank",
                title: "Not Found",
                status: 404,
                error: "not_found",
              },
              {
                status: 404,
                headers: { "content-type": "application/problem+json" },
              },
            )
          : Response.json(page),
      );

      expect(await screen.findByText("Corner Cafe")).toBeInTheDocument();
      expect(screen.queryByRole("alert")).not.toBeInTheDocument();
      expect(document.querySelector("[aria-current]")).toBeNull();
    });

    it("showLatestDropsAroundAndReloadsFromTheTop", async () => {
      const urls: string[] = [];
      renderAt(["/accounts/a1?tx=t2"], {}, undefined, (url) => {
        urls.push(url);
        return Response.json(page);
      });

      await userEvent.click(
        await screen.findByRole("button", { name: "Show latest transactions" }),
      );

      await waitFor(() => expect(urls.at(-1)).not.toContain("around="));
      expect(
        screen.queryByRole("button", { name: "Show latest transactions" }),
      ).not.toBeInTheDocument();
    });

    it("clearingASearchDoesNotJumpBackToTheOpenedPurchase", async () => {
      const urls: string[] = [];
      renderAt(["/accounts/a1?tx=t2"], {}, undefined, (url) => {
        urls.push(url);
        return Response.json(page);
      });
      const box = await screen.findByRole("searchbox");
      await screen.findByText("Hardware Store");

      await userEvent.type(box, "cafe");
      await waitFor(() => expect(urls.at(-1)).toContain("q=cafe"));
      await userEvent.clear(box);

      await waitFor(() => {
        expect(urls.at(-1)).not.toContain("q=cafe");
        expect(urls.at(-1)).not.toContain("around=");
      });
    });

    it("anOpenedPurchaseStaysWithItsAccount", async () => {
      const urls: string[] = [];
      const router = renderAt(["/accounts/a1?tx=t2"], {}, undefined, (url) => {
        urls.push(url);
        return Response.json(page);
      });
      await screen.findByText("Hardware Store");

      await router.navigate("/accounts/a2");
      await screen.findByRole("heading", { name: "Savings" });
      await waitFor(() =>
        expect(urls.some((u) => u.includes("/accounts/a2/"))).toBe(true),
      );
      await screen.findByText("Hardware Store");

      const a2 = urls.filter((u) => u.includes("/accounts/a2/"));
      expect(a2.some((u) => u.includes("around="))).toBe(false);
      expect(
        screen.queryByRole("button", { name: "Show latest transactions" }),
      ).not.toBeInTheDocument();
      expect(document.querySelector("[aria-current]")).toBeNull();

      // Back on the first account, the old purchase doesn't open again.
      const before = urls.length;
      await router.navigate("/accounts/a1");
      await screen.findByRole("heading", { name: "Roth IRA" });
      await screen.findByText("Hardware Store");
      expect(urls.slice(before).some((u) => u.includes("around="))).toBe(false);
      expect(
        screen.queryByRole("button", { name: "Show latest transactions" }),
      ).not.toBeInTheDocument();
    });

    it("openingAPurchaseClearsTheAccountSearch", async () => {
      const urls: string[] = [];
      const router = renderAt(["/accounts/a1"], {}, undefined, (url) => {
        urls.push(url);
        return Response.json(page);
      });
      const box = await screen.findByRole("searchbox");
      await userEvent.type(box, "cafe");
      await waitFor(() => expect(urls.at(-1)).toContain("q=cafe"));

      await router.navigate("/accounts/a1?tx=t2");

      await waitFor(() => expect(urls.at(-1)).toContain("around=t2"));
      expect(urls.at(-1)).not.toContain("q=");
      expect(screen.getByRole("searchbox")).toHaveValue("");
      // The search debounce mustn't drop the purchase once it fires.
      await new Promise((resolve) => setTimeout(resolve, 400));
      expect(urls.at(-1)).toContain("around=t2");
      expect(
        (await screen.findByText("Hardware Store")).closest("[aria-current]"),
      ).toHaveAttribute("aria-current", "true");
    });

    it("showLatestMovesFocusToTheSearchBox", async () => {
      renderAt(["/accounts/a1?tx=t2"], {}, undefined, () =>
        Response.json(page),
      );

      await userEvent.click(
        await screen.findByRole("button", { name: "Show latest transactions" }),
      );

      expect(screen.getByRole("searchbox")).toHaveFocus();
    });
  });

  it("theTagFilterNarrowsTheListAndLivesInTheAddress", async () => {
    const urls: string[] = [];
    const router = renderAt(["/accounts/a1?tagId=t1"], {}, undefined, (url) => {
      urls.push(url);
      return Response.json({ items: [], months: [] });
    });

    expect(
      await screen.findByText("No transactions match this tag filter."),
    ).toBeInTheDocument();
    expect(urls.at(-1)).toContain("?tagId=t1");

    await userEvent.click(screen.getByRole("button", { name: "Tags (1)" }));
    await userEvent.click(screen.getByRole("checkbox", { name: "Untagged" }));

    await waitFor(() => expect(urls.at(-1)).toContain("untagged=true"));
    expect(router.state.location.search).toBe("?tagId=t1&untagged=true");
  });
});
