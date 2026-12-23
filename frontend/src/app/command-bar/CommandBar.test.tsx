import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { createMemoryRouter, RouterProvider } from "react-router";
import { afterEach, describe, expect, it, vi } from "vitest";
import { CommandBar } from "@/app/command-bar/CommandBar";
import {
  AddAccountContext,
  AddAssetContext,
  LinkBankContext,
} from "@/lib/add-account";

type Role = "admin" | "member" | "guest";

const me = (role: Role) => ({
  id: "p1",
  displayName: "Sam",
  email: "sam@example.com",
  household: { id: "h1", name: "Rivera household" },
  role,
  households: [{ id: "h1", name: "Rivera household", role }],
});

const accounts = [
  { id: "acc-1", name: "Chase checking", mask: "1234", currency: "USD" },
  { id: "acc-2", name: "Amex Gold", mask: "9876", currency: "USD" },
];

const amazonHit = (id: string, pending = false) => ({
  id,
  accountId: "acc-2",
  accountName: "Amex Gold",
  accountMask: "9876",
  date: "2026-12-03",
  merchantName: "Amazon",
  description: "AMAZON MKTPLACE",
  categoryName: "Shopping",
  amount: "-42.50",
  currency: "USD",
  pending,
  openId: id,
});

type Handler = (path: string) => Response | Promise<Response> | undefined;

/** Fetch answers the test's handler first, then sensible defaults. Records every path asked for. */
function stubFetch(role: Role, handler: Handler = () => undefined) {
  const paths: string[] = [];
  vi.stubGlobal(
    "fetch",
    vi.fn(async (input: string) => {
      paths.push(input);
      const answer = handler(input);
      if (answer) return answer;
      const path = input.split("?")[0];
      if (path === "/api/v1/me") return Response.json(me(role));
      if (path === "/api/v1/accounts") return Response.json(accounts);
      if (path === "/api/v1/search/transactions")
        return Response.json({
          hits: [],
          merchantKey: null,
          merchantName: null,
        });
      return Response.json([]);
    }),
  );
  return paths;
}

function renderBar({
  role = "admin" as Role,
  handler,
}: { role?: Role; handler?: Handler } = {}) {
  const paths = stubFetch(role, handler);
  const queryClient = new QueryClient({
    defaultOptions: { queries: { retry: false } },
  });
  const router = createMemoryRouter(
    [
      {
        path: "*",
        element: (
          <>
            <input aria-label="Page field" />
            <button type="button">Page button</button>
            <CommandBar variant="bar" />
          </>
        ),
      },
    ],
    { initialEntries: ["/"] },
  );
  render(
    <QueryClientProvider client={queryClient}>
      <AddAccountContext value={vi.fn()}>
        <AddAssetContext value={vi.fn()}>
          <LinkBankContext value={{ start: vi.fn(), busy: false, error: null }}>
            <RouterProvider router={router} />
          </LinkBankContext>
        </AddAssetContext>
      </AddAccountContext>
    </QueryClientProvider>,
  );
  return { router, paths };
}

const bar = () => screen.getByRole("combobox");
const optionTexts = () =>
  screen.queryAllByRole("option").map((o) => o.textContent ?? "");

afterEach(() => {
  vi.unstubAllGlobals();
  localStorage.clear();
});

describe("CommandBar", () => {
  it("isAComboboxWithAListbox", async () => {
    const user = userEvent.setup();
    renderBar();
    const input = bar();
    expect(input).toHaveAttribute("aria-expanded", "false");

    await user.click(input);
    await user.keyboard("/");

    expect(input).toHaveAttribute("aria-expanded", "true");
    const listbox = screen.getByRole("listbox");
    expect(input).toHaveAttribute("aria-controls", listbox.id);
    const first = within(listbox).getAllByRole("option")[0];
    expect(input).toHaveAttribute("aria-activedescendant", first.id);
    expect(first).toHaveAttribute("aria-selected", "true");
  });

  it("slashShowsCommandsWithTheirExpectedWord", async () => {
    const user = userEvent.setup();
    renderBar();
    await user.click(bar());
    await user.keyboard("/");

    const row = optionTexts().find((t) => t.includes("/transactions"));
    expect(row).toContain("<merchant or keyword>");
    expect(row).toContain("Find a purchase");
    expect(
      screen.getByText(/↑ ↓ move · Tab complete · ↵ run · esc/),
    ).toBeInTheDocument();
  });

  it("typingNarrowsAndTabCompletes", async () => {
    const user = userEvent.setup();
    renderBar();
    await user.click(bar());
    await user.keyboard("/tr");

    expect(optionTexts()).toHaveLength(1);
    expect(optionTexts()[0]).toContain("/transactions");

    await user.keyboard("{Tab}");
    expect(bar()).toHaveValue("/transactions ");
    expect(bar()).toHaveFocus();
  });

  it("tabCompletesTheArgumentToTheHighlightedSuggestion", async () => {
    const user = userEvent.setup();
    renderBar();
    await user.click(bar());
    await user.keyboard("/accounts ");
    await screen.findByRole("option", { name: /Chase checking/ });

    // ↓ moves the highlight first, so Tab takes the second account.
    await user.keyboard("{ArrowDown}{Tab}");
    expect(bar()).toHaveValue("/accounts Amex Gold");
  });

  it("afterChoosingACommandTheHintShows", async () => {
    const user = userEvent.setup();
    renderBar();
    await user.click(bar());
    await user.keyboard("/tr{Tab}");

    expect(screen.getByTestId("command-hint")).toHaveTextContent(
      "merchant or keyword",
    );

    await user.keyboard("a");
    expect(screen.queryByTestId("command-hint")).not.toBeInTheDocument();
  });

  it("placeholderShowsAtRestAndOnFocus", async () => {
    const user = userEvent.setup();
    renderBar();
    const input = bar();
    // At rest: the placeholder and a decorative shortcut chip (jsdom isn't a Mac); the name stays.
    expect(input).toHaveAttribute("placeholder", "Search or Type /");
    expect(input).toHaveAccessibleName("Search or run a command");
    expect(screen.getByText("Ctrl K")).toHaveAttribute("aria-hidden", "true");

    // Focused with nothing typed: the same placeholder; the chip goes.
    await user.click(input);
    expect(input).toHaveAttribute("placeholder", "Search or Type /");
    expect(screen.queryByText("Ctrl K")).not.toBeInTheDocument();

    // After a command is chosen, the expected word shows faintly as before.
    await user.keyboard("/tr{Tab}");
    expect(input).toHaveValue("/transactions ");
    expect(screen.getByTestId("command-hint")).toHaveTextContent(
      "merchant or keyword",
    );
  });

  it("focusingTheEmptyBarShowsNoList", async () => {
    const user = userEvent.setup();
    renderBar();
    const input = bar();

    await user.click(input);
    expect(input).toHaveFocus();
    expect(input).toHaveAttribute("aria-expanded", "false");
    expect(screen.queryByRole("listbox")).not.toBeInTheDocument();
    // Tab with nothing typed completes nothing.
    await user.keyboard("{Tab}");
    expect(input).toHaveValue("");

    // A slash opens the commands; deleting back to empty closes them again.
    await user.click(input);
    await user.keyboard("/");
    expect(input).toHaveAttribute("aria-expanded", "true");
    expect(optionTexts().some((t) => t.includes("/transactions"))).toBe(true);
    await user.keyboard("{Backspace}");
    expect(input).toHaveAttribute("aria-expanded", "false");
    expect(screen.queryByRole("listbox")).not.toBeInTheDocument();

    // Plain text still searches everything in groups.
    await user.keyboard("cha");
    expect(
      await screen.findByRole("option", { name: /Chase checking/ }),
    ).toBeInTheDocument();
    expect(optionTexts().some((t) => t.includes("/transactions"))).toBe(false);
  });

  it("enterDoesNothingWhileTheListIsClosed", async () => {
    const user = userEvent.setup();
    const { router } = renderBar();
    const input = bar();

    await user.click(input);
    await user.keyboard("{ArrowDown}{Enter}");
    expect(router.state.location.pathname).toBe("/");
    expect(input).toHaveFocus();

    await user.keyboard("   ");
    expect(input).toHaveAttribute("aria-expanded", "false");
    await user.keyboard("{ArrowDown}{Enter}");
    expect(router.state.location.pathname).toBe("/");
    expect(input).toHaveValue("   ");
  });

  it("enterRunsTheHighlightedRow", async () => {
    const user = userEvent.setup();
    const { router } = renderBar();
    await user.click(bar());
    await user.keyboard("/go rep");
    await screen.findByRole("option", { name: /Reports/ });

    await user.keyboard("{Enter}");

    expect(router.state.location.pathname).toBe("/reports");
    expect(bar()).toHaveValue("");
  });

  it("goOffersSettingsSectionsFromTheRoutes", async () => {
    const user = userEvent.setup();
    const { router } = renderBar();
    await user.click(bar());
    await user.keyboard("/go house");
    await screen.findByRole("option", { name: /Household/ });

    await user.keyboard("{Enter}");

    expect(router.state.location.pathname).toBe("/settings/household");
  });

  it("transactionsShowsPurchasesAndTheReportsLink", async () => {
    const user = userEvent.setup();
    const { router, paths } = renderBar({
      handler: (path) =>
        path.startsWith("/api/v1/search/transactions")
          ? Response.json({
              hits: [amazonHit("tx-1", true), amazonHit("tx-2")],
              merchantKey: "amazon",
              merchantName: "Amazon",
            })
          : undefined,
    });
    await user.click(bar());
    await user.keyboard("/transactions amaz");

    const link = await screen.findByRole("option", {
      name: "Show 'Amazon' in Reports →",
    });
    const rows = screen
      .getAllByRole("option")
      .filter((o) => o !== link)
      .map((o) => o.textContent ?? "");
    expect(rows).toHaveLength(2);
    expect(rows[0]).toContain("Dec 3, 2026");
    expect(rows[0]).toContain("Amazon");
    expect(rows[0]).toContain("Amex Gold ··9876");
    expect(rows[0]).toContain("Shopping");
    expect(rows[0]).toContain("-$42.50");
    expect(rows[0]).toContain("Pending");
    expect(rows[1]).not.toContain("Pending");
    expect(paths).toContain("/api/v1/search/transactions?q=amaz&limit=8");

    // The link row's wrapper is only layout inside the listbox.
    expect(link.parentElement).toHaveAttribute("role", "presentation");

    // Enter opens the purchase in its account.
    await user.keyboard("{Enter}");
    expect(router.state.location.pathname).toBe("/accounts/acc-2");
    expect(router.state.location.search).toBe("?tx=tx-1");
  });

  it("aSplitPurchaseOpensItsNewestLine", async () => {
    const user = userEvent.setup();
    const { router } = renderBar({
      handler: (path) =>
        path.startsWith("/api/v1/search/transactions")
          ? Response.json({
              hits: [{ ...amazonHit("parent-1"), openId: "line-1" }],
              merchantKey: null,
              merchantName: null,
            })
          : undefined,
    });
    await user.click(bar());
    await user.keyboard("/transactions amaz");
    await screen.findByRole("option", { name: /Amazon/ });

    await user.keyboard("{Enter}");

    expect(router.state.location.pathname).toBe("/accounts/acc-2");
    expect(router.state.location.search).toBe("?tx=line-1");
  });

  it("aPendingSearchNeverRunsTheOlderPurchases", async () => {
    const user = userEvent.setup();
    const { router } = renderBar({
      handler: (path) => {
        if (path === "/api/v1/search/transactions?q=amazon&limit=8")
          return Response.json({
            hits: [amazonHit("tx-amazon")],
            merchantKey: null,
            merchantName: null,
          });
        // The new search never answers.
        if (path.startsWith("/api/v1/search/transactions?q=starbucks"))
          return new Promise<Response>(() => {});
        return undefined;
      },
    });
    await user.click(bar());
    await user.keyboard("amazon");
    await screen.findByRole("option", { name: /Amazon/ });

    await user.clear(bar());
    await user.keyboard("starbucks");
    await new Promise((resolve) => setTimeout(resolve, 250));
    expect(screen.queryByRole("option", { name: /Amazon/ })).toBeNull();
    await user.keyboard("{Enter}");

    expect(router.state.location.pathname).toBe("/");
  });

  it("purchaseStatusShowsBesideOtherGroups", async () => {
    const user = userEvent.setup();
    let fail = false;
    renderBar({
      handler: (path) => {
        if (!path.startsWith("/api/v1/search/transactions")) return undefined;
        if (fail)
          return Response.json(
            { type: "about:blank", title: "Boom", status: 500 },
            {
              status: 500,
              headers: { "content-type": "application/problem+json" },
            },
          );
        return new Promise<Response>(() => {});
      },
    });
    await user.click(bar());
    await user.keyboard("chase");

    await screen.findByRole("option", { name: /Chase checking/ });
    expect(await screen.findByRole("status")).toHaveTextContent(
      "Searching purchases…",
    );

    fail = true;
    await user.keyboard(" c");
    expect(
      await screen.findByText("Couldn't search purchases right now."),
    ).toBeInTheDocument();
    expect(screen.getByRole("option", { name: /Chase checking/ })).toBeTruthy();
  });

  it("accountsAlsoMatchTheirBanksName", async () => {
    const user = userEvent.setup();
    const { router } = renderBar({
      handler: (path) =>
        path === "/api/v1/accounts"
          ? Response.json([
              {
                id: "acc-3",
                name: "Everyday Checking",
                institutionName: "Chase",
                mask: "5555",
                currency: "USD",
              },
              { id: "acc-4", name: "Cash jar", currency: "USD" },
              {
                id: "acc-1",
                name: "Chase checking",
                institutionName: "Chase",
                mask: "1234",
                currency: "USD",
              },
            ])
          : undefined,
    });
    await user.click(bar());
    await user.keyboard("chase");

    const group = await screen.findByRole("group", { name: "Accounts" });
    await within(group).findByRole("option", { name: /Everyday Checking/ });
    // A name match comes before a bank-only match; the bank shows in the detail.
    expect(
      within(group)
        .getAllByRole("option")
        .map((o) => o.textContent),
    ).toEqual([
      "Chase checkingChase · ··1234",
      "Everyday CheckingChase · ··5555",
    ]);

    await user.clear(bar());
    await user.keyboard("/accounts chase");
    await screen.findByRole("option", { name: /Everyday Checking/ });
    expect(optionTexts()).toEqual([
      "Chase checkingChase · ··1234",
      "Everyday CheckingChase · ··5555",
    ]);
    // Tab completes to the account's own name.
    await user.keyboard("{ArrowDown}{Tab}");
    expect(bar()).toHaveValue("/accounts Everyday Checking");
    await user.keyboard("{Enter}");
    expect(router.state.location.pathname).toBe("/accounts/acc-3");
  });

  it("plainTextAlsoListsMerchantsAndCategories", async () => {
    const user = userEvent.setup();
    const { router, paths } = renderBar({
      handler: (path) => {
        if (path === "/api/v1/reports/merchants?scope=household&q=gro")
          return Response.json([
            {
              merchantKey: "grocery-outlet",
              merchant: "Grocery Outlet",
              count: 4,
            },
          ]);
        if (path === "/api/v1/categories")
          return Response.json([
            {
              key: "food",
              name: "Food",
              kind: "SPENDING",
              categories: [{ key: "food.groceries", name: "Groceries" }],
            },
            {
              key: "transfer",
              name: "Transfers",
              kind: "TRANSFER",
              categories: [],
            },
          ]);
        return undefined;
      },
    });
    await user.click(bar());
    await user.keyboard("gro");

    await screen.findByRole("option", { name: /Grocery Outlet/ });
    await screen.findByRole("option", { name: /Groceries/ });
    expect(
      screen.getAllByRole("group").map((g) => g.getAttribute("aria-label")),
    ).toEqual(["Merchants", "Categories"]);
    expect(paths).toContain("/api/v1/reports/merchants?scope=household&q=gro");

    await user.keyboard("{Enter}");
    expect(router.state.location.pathname).toBe("/reports");
    expect(router.state.location.search).toBe("?merchantKey=grocery-outlet");

    await user.click(bar());
    await user.keyboard("groc");
    await screen.findByRole("option", { name: /Groceries/ });
    await user.click(screen.getByRole("option", { name: /Groceries/ }));
    expect(router.state.location.search).toBe("?categoryKey=food.groceries");
  });

  it("theReportsLinkOpensReportsForThatMerchant", async () => {
    const user = userEvent.setup();
    const { router } = renderBar({
      handler: (path) =>
        path.startsWith("/api/v1/search/transactions")
          ? Response.json({
              hits: [amazonHit("tx-1")],
              merchantKey: "amazon",
              merchantName: "Amazon",
            })
          : undefined,
    });
    await user.click(bar());
    await user.keyboard("/transactions amaz");
    await screen.findByRole("option", { name: "Show 'Amazon' in Reports →" });

    await user.keyboard("{ArrowDown}{Enter}");

    expect(router.state.location.pathname).toBe("/reports");
    expect(router.state.location.search).toBe("?merchantKey=amazon");
  });

  it("staleResultsNeverReplaceNewerOnes", async () => {
    const user = userEvent.setup();
    let releaseOld: (() => void) | undefined;
    renderBar({
      handler: (path) => {
        if (path === "/api/v1/search/transactions?q=am&limit=8")
          return new Promise<Response>((resolve) => {
            releaseOld = () =>
              resolve(
                Response.json({
                  hits: [{ ...amazonHit("old"), merchantName: "Old answer" }],
                  merchantKey: null,
                  merchantName: null,
                }),
              );
          });
        if (path === "/api/v1/search/transactions?q=amaz&limit=8")
          return Response.json({
            hits: [{ ...amazonHit("new"), merchantName: "New answer" }],
            merchantKey: null,
            merchantName: null,
          });
        return undefined;
      },
    });
    await user.click(bar());
    await user.keyboard("/transactions am");
    await waitFor(() => expect(releaseOld).toBeDefined());
    await user.keyboard("az");
    await screen.findByRole("option", { name: /New answer/ });

    releaseOld!();
    await new Promise((resolve) => setTimeout(resolve, 50));

    expect(
      screen.getByRole("option", { name: /New answer/ }),
    ).toBeInTheDocument();
    expect(screen.queryByRole("option", { name: /Old answer/ })).toBeNull();
  });

  it("plainTextSearchesEverythingInGroups", async () => {
    const user = userEvent.setup();
    renderBar({
      handler: (path) =>
        path.startsWith("/api/v1/search/transactions")
          ? Response.json({
              hits: [{ ...amazonHit("tx-9"), merchantName: "Chase fee" }],
              merchantKey: null,
              merchantName: null,
            })
          : undefined,
    });
    await user.click(bar());
    await user.keyboard("cha");

    await screen.findByRole("option", { name: /Chase fee/ });
    const groups = screen.getAllByRole("group");
    expect(groups.map((g) => g.getAttribute("aria-label"))).toEqual([
      "Accounts",
      "Purchases",
    ]);
    expect(
      within(groups[0]).getByRole("option", { name: /Chase checking/ }),
    ).toBeInTheDocument();
  });

  it("guestsSeeNoEditingCommands", async () => {
    const user = userEvent.setup();
    renderBar({ role: "guest" });
    await screen.findByRole("combobox");
    // Wait for `me`, so the list reflects the role.
    await user.click(bar());
    await user.keyboard("/");
    await waitFor(() =>
      expect(optionTexts().some((t) => t.includes("/theme"))).toBe(true),
    );

    const names = optionTexts().join(" ");
    expect(names).not.toMatch(/\/review|\/add|\/invite|\/household|\/chat/);
  });

  it("adminsSeeReviewAndInviteButNotChat", async () => {
    const user = userEvent.setup();
    renderBar({ role: "admin" });
    await user.click(bar());
    await user.keyboard("/");
    await waitFor(() =>
      expect(optionTexts().some((t) => t.includes("/invite"))).toBe(true),
    );
    const names = optionTexts().join(" ");
    expect(names).toContain("/review");
    expect(names).not.toContain("/chat");
    expect(names).not.toContain("/household");
  });

  it("tabNeverCompletesToAHiddenCommand", async () => {
    const user = userEvent.setup();
    renderBar({ role: "guest" });
    await user.click(bar());
    await user.keyboard("/in");
    await waitFor(() => expect(optionTexts()).toHaveLength(0));

    await user.keyboard("{Tab}");
    expect(bar()).toHaveValue("/in");
  });

  it("reviewRunsToMoney", async () => {
    const user = userEvent.setup();
    const { router } = renderBar({ role: "member" });
    await user.click(bar());
    await user.keyboard("/review");
    await screen.findByRole("option", { name: /\/review/ });

    await user.keyboard("{Enter}");
    expect(router.state.location.pathname).toBe("/money");
  });

  it("slashAndCmdKFocusTheBar", async () => {
    const user = userEvent.setup();
    renderBar();
    const button = screen.getByRole("button", { name: "Page button" });
    button.focus();

    await user.keyboard("/");
    expect(bar()).toHaveFocus();
    expect(bar()).toHaveValue("/");

    await user.keyboard("{Escape}");
    expect(button).toHaveFocus();

    await user.keyboard("{Meta>}k{/Meta}");
    expect(bar()).toHaveFocus();
    await user.keyboard("{Escape}");

    await user.keyboard("{Control>}k{/Control}");
    expect(bar()).toHaveFocus();
    await user.keyboard("{Escape}");

    // A slash typed into a text field is just a slash.
    const field = screen.getByRole("textbox", { name: "Page field" });
    await user.click(field);
    await user.keyboard("/");
    expect(field).toHaveFocus();
    expect(field).toHaveValue("/");
  });

  it("escapeClosesAndReturnsFocus", async () => {
    const user = userEvent.setup();
    renderBar();
    const button = screen.getByRole("button", { name: "Page button" });
    button.focus();
    await user.keyboard("{Control>}k{/Control}");
    await user.keyboard("/go");
    expect(screen.getByRole("listbox")).toBeInTheDocument();

    await user.keyboard("{Escape}");

    expect(screen.queryByRole("listbox")).not.toBeInTheDocument();
    expect(bar()).toHaveAttribute("aria-expanded", "false");
    expect(bar()).toHaveValue("");
    expect(button).toHaveFocus();
  });

  it("noMatchesShowsAMessage", async () => {
    const user = userEvent.setup();
    renderBar();
    await user.click(bar());
    await user.keyboard("/zzz");

    expect(screen.getByText("No commands match '/zzz'")).toBeInTheDocument();
    expect(screen.queryAllByRole("option")).toHaveLength(0);

    await user.clear(bar());
    await user.keyboard("/transactions qqqq");
    expect(
      await screen.findByText("No purchases match 'qqqq'"),
    ).toBeInTheDocument();
  });

  it("merchantSuggestionsComeFromTheServerList", async () => {
    const user = userEvent.setup();
    const { router, paths } = renderBar({
      handler: (path) => {
        // Blank, the server lists the most used merchants; typed, the ones matching.
        if (path === "/api/v1/reports/merchants?scope=household")
          return Response.json([
            { merchantKey: "costco", merchant: "Costco", count: 9 },
          ]);
        if (path === "/api/v1/reports/merchants?scope=household&q=tra")
          return Response.json([
            { merchantKey: "trader-joes", merchant: "Trader Joe's", count: 3 },
          ]);
        return undefined;
      },
    });
    await user.click(bar());
    await user.keyboard("/merchant tra");

    await screen.findByRole("option", { name: /Trader Joe's/ });
    // Only what the server listed: nothing is made up from the typed text.
    expect(optionTexts()).toEqual(["Trader Joe's"]);
    expect(paths).toContain("/api/v1/reports/merchants?scope=household&q=tra");

    await user.keyboard("{Enter}");
    expect(router.state.location.pathname).toBe("/reports");
    expect(router.state.location.search).toBe("?merchantKey=trader-joes");
  });

  it("themeSetsTheTheme", async () => {
    const user = userEvent.setup();
    renderBar();
    await user.click(bar());
    await user.keyboard("/theme da");
    await screen.findByRole("option", { name: /Dark/ });

    await user.keyboard("{Enter}");
    expect(document.documentElement.dataset.theme).toBe("dark");
    expect(localStorage.getItem("theme")).toBe("dark");
  });
});
