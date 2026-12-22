import { act, render, screen, waitFor, within } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { AddAccountProvider } from "@/app/add-account/AddAccountProvider";
import { text as connectionsText } from "@/features/connections/text";
import {
  useAddAccount,
  type AddAccountKind,
  type AddAccountPreset,
} from "@/lib/add-account";

// Link itself isn't under test: it is ready only when a test says so, and never really opens.
let linkOptions: { onExit: (error: unknown) => void } | null = null;
let linkReady = false;
vi.mock("react-plaid-link", () => ({
  usePlaidLink: (options: { onExit: (error: unknown) => void }) => {
    linkOptions = options;
    return { open: vi.fn(), ready: linkReady, error: null };
  },
}));

const CONNECTIONS = "/api/v1/connections";
const LINK_TOKEN = "/api/v1/connections/link-token";

let linkTokenPosts = 0;

type Setup = {
  plaidConfigured?: boolean;
  itemLimit?: number;
  itemsUsed?: number;
  linkToken?: () => Promise<Response> | Response;
};

function stubFetch({
  plaidConfigured = true,
  itemLimit = 10,
  itemsUsed = 0,
  linkToken = () => Response.json({ linkToken: "t" }),
}: Setup = {}) {
  vi.stubGlobal(
    "fetch",
    vi.fn(async (input: RequestInfo | URL, init: RequestInit = {}) => {
      const path = typeof input === "string" ? input : String(input);
      const method = (init.method ?? "GET").toUpperCase();
      if (path === CONNECTIONS && method === "GET") {
        return new Response(
          JSON.stringify({
            plaidConfigured,
            itemLimit,
            itemsUsed,
            connections: [],
          }),
          { headers: { "Content-Type": "application/json" } },
        );
      }
      if (path === LINK_TOKEN && method === "POST") {
        linkTokenPosts += 1;
        return linkToken();
      }
      if (path === "/api/v1/accounts/assets/options" && method === "GET") {
        return Response.json({ addressLookup: false });
      }
      if (path === "/api/v1/accounts" && method === "GET") {
        return Response.json([]);
      }
      throw new Error(`Unexpected fetch: ${method} ${path}`);
    }),
  );
}

type OpenArgs = [kind?: AddAccountKind, preset?: AddAccountPreset];

function Opener({ args }: { args: OpenArgs }) {
  const open = useAddAccount();
  return (
    <button type="button" onClick={() => open(...args)}>
      open
    </button>
  );
}

async function renderAndOpen(...args: OpenArgs) {
  render(
    <QueryClientProvider
      client={
        new QueryClient({ defaultOptions: { queries: { retry: false } } })
      }
    >
      <AddAccountProvider>
        <Opener args={args} />
      </AddAccountProvider>
    </QueryClientProvider>,
  );
  await userEvent.click(screen.getByRole("button", { name: "open" }));
}

beforeEach(() => {
  linkTokenPosts = 0;
  linkReady = false;
  linkOptions = null;
  document.cookie = "XSRF-TOKEN=test-token";
});

afterEach(() => {
  vi.unstubAllGlobals();
  document.cookie = "XSRF-TOKEN=; expires=Thu, 01 Jan 1970 00:00:00 GMT";
});

const plaidButton = () =>
  screen.findByRole("button", { name: /Link with Plaid/ });

describe("AddAccountProvider", () => {
  it("opensOnTheMethodStepForTheKind", async () => {
    stubFetch();
    await renderAndOpen("debt");

    expect(
      await screen.findByRole("heading", {
        name: "How would you like to add it?",
      }),
    ).toBeInTheDocument();
    expect(await plaidButton()).toBeInTheDocument();
    expect(
      screen.getByRole("button", { name: /Add manually/ }),
    ).toBeInTheDocument();
  });

  it("creditCardPresetsTheCard", async () => {
    stubFetch();
    await renderAndOpen("debt", { liability: "card" });

    expect(
      await screen.findByRole("heading", {
        name: "How would you like to add it?",
      }),
    ).toBeInTheDocument();
    await userEvent.click(
      await screen.findByRole("button", { name: /Add manually/ }),
    );
    expect(await screen.findByLabelText("Type")).toHaveValue("debt");
    expect(screen.getByLabelText("Type of debt")).toHaveValue("card");
  });

  it("loanLeavesTheDebtTypeToChoose", async () => {
    stubFetch();
    await renderAndOpen("debt", { liability: "loan" });

    expect(
      await screen.findByRole("heading", {
        name: "How would you like to add it?",
      }),
    ).toBeInTheDocument();
    await userEvent.click(
      await screen.findByRole("button", { name: /Add manually/ }),
    );
    expect(await screen.findByLabelText("Type of debt")).toHaveValue("");
  });

  it("manualOpensTheFormOnTheKind", async () => {
    stubFetch();
    await renderAndOpen("debt");

    await userEvent.click(
      await screen.findByRole("button", { name: /Add manually/ }),
    );

    expect(await screen.findByLabelText("Type")).toHaveValue("debt");
    expect(
      screen.queryByRole("button", { name: /Link with Plaid/ }),
    ).not.toBeInTheDocument();
  });

  it("withoutPlaidOpensTheManualForm", async () => {
    stubFetch({ plaidConfigured: false });
    await renderAndOpen("debt");

    expect(await screen.findByLabelText("Type")).toHaveValue("debt");
    expect(
      screen.queryByRole("button", { name: /Link with Plaid/ }),
    ).not.toBeInTheDocument();
    expect(linkTokenPosts).toBe(0);
  });

  it("linkTokenErrorShowsInThePopUp", async () => {
    stubFetch({ linkToken: () => new Response("{}", { status: 503 }) });
    await renderAndOpen("debt");

    await userEvent.click(await plaidButton());

    const dialog = screen.getByRole("dialog");
    expect(await screen.findByRole("alert")).toBeInTheDocument();
    expect(dialog).toContainElement(screen.getByRole("alert"));
    await waitFor(async () => expect(await plaidButton()).toBeEnabled());
  });

  it("plaidOptionDisabledWhileLinking", async () => {
    stubFetch({ linkToken: () => new Promise<Response>(() => {}) });
    await renderAndOpen("debt");

    await userEvent.click(await plaidButton());

    await waitFor(() =>
      expect(
        screen.getByRole("button", { name: /Link with Plaid/ }),
      ).toBeDisabled(),
    );
    expect(linkTokenPosts).toBe(1);
  });

  it("manualDisabledWhileLinking", async () => {
    stubFetch({ linkToken: () => new Promise<Response>(() => {}) });
    await renderAndOpen("debt");

    await userEvent.click(await plaidButton());

    await waitFor(() =>
      expect(
        screen.getByRole("button", { name: /Add manually/ }),
      ).toBeDisabled(),
    );
  });

  it("plaidDisabledAtTheItemLimit", async () => {
    stubFetch({ itemLimit: 10, itemsUsed: 10 });
    await renderAndOpen("debt");

    await waitFor(async () => expect(await plaidButton()).toBeDisabled());
    expect(screen.getByText(connectionsText.limit.used(10, 10))).toBeVisible();
    expect(screen.getByRole("button", { name: /Add manually/ })).toBeEnabled();
  });

  it("linkErrorBringsThePopUpBack", async () => {
    linkReady = true;
    stubFetch();
    await renderAndOpen("debt");

    await userEvent.click(await plaidButton());
    await waitFor(() =>
      expect(screen.queryByRole("dialog")).not.toBeInTheDocument(),
    );

    act(() => linkOptions?.onExit({ error_code: "INTERNAL_SERVER_ERROR" }));

    const dialog = await screen.findByRole("dialog");
    expect(
      screen.getByRole("heading", { name: "How would you like to add it?" }),
    ).toBeInTheDocument();
    expect(dialog).toContainElement(screen.getByRole("alert"));
  });

  it("escapeCloses", async () => {
    stubFetch();
    await renderAndOpen("debt");
    await plaidButton();

    await userEvent.keyboard("{Escape}");

    expect(screen.queryByRole("dialog")).not.toBeInTheDocument();
  });
});

describe("the type list", () => {
  const rows = (names: string[]) =>
    names.forEach((n) =>
      expect(screen.getByRole("button", { name: new RegExp(`^${n}`) })),
    );

  it("chooseTypeAllListsSevenTypesInOrder", async () => {
    stubFetch();
    await renderAndOpen(undefined, { chooseType: "all" });

    expect(
      await screen.findByRole("heading", { name: "New account" }),
    ).toBeInTheDocument();
    const dialog = screen.getByRole("dialog");
    const names = within(dialog)
      .getAllByRole("button")
      .filter((b) => b.getAttribute("aria-label") !== "Close")
      .map((b) => b.querySelector(".font-semibold")?.textContent);
    expect(names).toEqual([
      "Cash",
      "Investment",
      "Property",
      "Vehicle",
      "Other asset",
      "Credit card",
      "Loan",
    ]);
  });

  it("chooseTypeAssetListsOnlyAssets", async () => {
    stubFetch();
    await renderAndOpen(undefined, { chooseType: "asset" });

    expect(
      await screen.findByRole("heading", { name: "New asset" }),
    ).toBeInTheDocument();
    rows(["Cash", "Investment", "Property", "Vehicle", "Other asset"]);
    expect(
      screen.queryByRole("button", { name: /^Loan/ }),
    ).not.toBeInTheDocument();
  });

  it("chooseTypeDebtListsOnlyDebts", async () => {
    stubFetch();
    await renderAndOpen(undefined, { chooseType: "debt" });

    expect(
      await screen.findByRole("heading", { name: "New debt" }),
    ).toBeInTheDocument();
    rows(["Credit card", "Loan"]);
    expect(
      screen.queryByRole("button", { name: /^Cash/ }),
    ).not.toBeInTheDocument();
  });

  it("cashGoesToHowWouldYouLikeToAddItWithBack", async () => {
    stubFetch();
    await renderAndOpen(undefined, { chooseType: "all" });

    await userEvent.click(await screen.findByRole("button", { name: /^Cash/ }));

    const heading = await screen.findByRole("heading", {
      name: "How would you like to add it?",
    });
    expect(heading).toHaveFocus();
    expect(await plaidButton()).toBeInTheDocument();

    const back = screen.getByRole("button", { name: "Back" });
    expect(back).toHaveTextContent("");
    expect(screen.queryByText("Back")).not.toBeInTheDocument();
    await userEvent.click(back);

    const list = await screen.findByRole("heading", { name: "New account" });
    expect(list).toHaveFocus();
    expect(screen.getAllByRole("dialog")).toHaveLength(1);
  });

  it("withoutPlaidTheManualFormStillOffersBack", async () => {
    stubFetch({ plaidConfigured: false });
    await renderAndOpen(undefined, { chooseType: "all" });

    await userEvent.click(await screen.findByRole("button", { name: /^Cash/ }));
    await userEvent.click(await screen.findByRole("button", { name: "Back" }));

    expect(
      await screen.findByRole("heading", { name: "New account" }),
    ).toBeInTheDocument();
  });

  it("creditCardPresetsTheCardFromTheList", async () => {
    stubFetch();
    await renderAndOpen(undefined, { chooseType: "all" });

    await userEvent.click(
      await screen.findByRole("button", { name: /^Credit card/ }),
    );
    await userEvent.click(
      await screen.findByRole("button", { name: /Add manually/ }),
    );

    expect(await screen.findByLabelText("Type")).toHaveValue("debt");
    expect(screen.getByLabelText("Type of debt")).toHaveValue("card");
  });

  it("vehicleOpensTheOtherTabWithCarPlaceholder", async () => {
    stubFetch();
    await renderAndOpen(undefined, { chooseType: "all" });

    await userEvent.click(
      await screen.findByRole("button", { name: /^Vehicle/ }),
    );

    expect(
      await screen.findByRole("heading", { name: "Add an asset" }),
    ).toBeInTheDocument();
    expect(screen.getAllByRole("dialog")).toHaveLength(1);
    expect(screen.getByLabelText("Name")).toHaveAttribute("placeholder", "Car");
  });

  it("propertyOpensTheHomeTab", async () => {
    stubFetch();
    await renderAndOpen(undefined, { chooseType: "all" });

    await userEvent.click(
      await screen.findByRole("button", { name: /^Property/ }),
    );

    expect(await screen.findByLabelText("Address")).toBeInTheDocument();
    expect(screen.getAllByRole("dialog")).toHaveLength(1);
  });

  it("otherAssetOpensTheOtherTabWithoutAPlaceholder", async () => {
    stubFetch();
    await renderAndOpen(undefined, { chooseType: "all" });

    await userEvent.click(
      await screen.findByRole("button", { name: /^Other asset/ }),
    );

    expect(await screen.findByLabelText("Name")).not.toHaveAttribute(
      "placeholder",
    );
  });

  it("addParamStillOpensStepTwoWithoutBack", async () => {
    stubFetch();
    await renderAndOpen("cash");

    expect(
      await screen.findByRole("heading", {
        name: "How would you like to add it?",
      }),
    ).toBeInTheDocument();
    expect(
      screen.queryByRole("button", { name: "Back" }),
    ).not.toBeInTheDocument();
  });

  it("institutionsButtonStillOpensStepTwo", async () => {
    stubFetch();
    await renderAndOpen();

    expect(
      await screen.findByRole("heading", {
        name: "How would you like to add it?",
      }),
    ).toBeInTheDocument();
    expect(await plaidButton()).toBeInTheDocument();
    expect(
      screen.queryByRole("button", { name: "Back" }),
    ).not.toBeInTheDocument();
  });
});

// The keys sit in <kbd> elements, so the hint's text spans several nodes.
const hint = (label: string) =>
  screen.getByText((_, el) => el?.tagName === "LI" && el.textContent === label);

describe("arrow keys", () => {
  const option = (name: string) =>
    screen.getByRole("button", { name: new RegExp(`^${name}`) });

  it("moveThroughTheTypeListAndWrap", async () => {
    stubFetch();
    await renderAndOpen(undefined, { chooseType: "all" });
    const heading = await screen.findByRole("heading", { name: "New account" });
    heading.focus();

    await userEvent.keyboard("{ArrowDown}");
    expect(option("Cash")).toHaveFocus();
    await userEvent.keyboard("{ArrowDown}");
    expect(option("Investment")).toHaveFocus();
    await userEvent.keyboard("{ArrowUp}{ArrowUp}");
    expect(option("Loan")).toHaveFocus();
    await userEvent.keyboard("{ArrowDown}");
    expect(option("Cash")).toHaveFocus();
    await userEvent.keyboard("{End}");
    expect(option("Loan")).toHaveFocus();
    await userEvent.keyboard("{Home}");
    expect(option("Cash")).toHaveFocus();
  });

  it("enterOnCreditCardGoesToStepTwoWithTheCard", async () => {
    stubFetch();
    await renderAndOpen(undefined, { chooseType: "all" });
    (await screen.findByRole("heading", { name: "New account" })).focus();

    await userEvent.keyboard("{End}{ArrowUp}");
    expect(option("Credit card")).toHaveFocus();
    await userEvent.keyboard("{Enter}");

    expect(
      await screen.findByRole("heading", {
        name: "How would you like to add it?",
      }),
    ).toBeInTheDocument();
    expect(screen.getByText("Add a credit card")).toBeInTheDocument();
  });

  it("moveBetweenTheTwoMethods", async () => {
    stubFetch();
    await renderAndOpen(undefined, { chooseType: "all" });
    await userEvent.click(await screen.findByRole("button", { name: /^Cash/ }));
    const heading = await screen.findByRole("heading", {
      name: "How would you like to add it?",
    });
    await waitFor(async () => expect(await plaidButton()).toBeEnabled());
    expect(heading).toHaveFocus();

    await userEvent.keyboard("{ArrowDown}");
    expect(option("Link with Plaid")).toHaveFocus();
    await userEvent.keyboard("{ArrowDown}");
    expect(option("Add manually")).toHaveFocus();
    await userEvent.keyboard("{ArrowDown}");
    expect(option("Link with Plaid")).toHaveFocus();
    await userEvent.keyboard("{ArrowUp}");
    expect(option("Add manually")).toHaveFocus();
  });

  it("hintsShowOnBothSteps", async () => {
    stubFetch();
    await renderAndOpen(undefined, { chooseType: "all" });
    await screen.findByRole("heading", { name: "New account" });
    expect(hint("↑ ↓ to navigate")).toBeInTheDocument();

    await userEvent.click(screen.getByRole("button", { name: /^Cash/ }));
    await screen.findByRole("heading", {
      name: "How would you like to add it?",
    });
    expect(hint("↑ ↓ to navigate")).toBeInTheDocument();
  });
});

describe("the X", () => {
  const closesWithX = async () => {
    expect(
      screen.queryByRole("button", { name: "Cancel" }),
    ).not.toBeInTheDocument();
    await userEvent.click(screen.getByRole("button", { name: "Close" }));
    expect(screen.queryByRole("dialog")).not.toBeInTheDocument();
  };

  it("closesTheTypeList", async () => {
    stubFetch();
    await renderAndOpen(undefined, { chooseType: "all" });
    await screen.findByRole("heading", { name: "New account" });
    await closesWithX();
  });

  it("closesStepTwo", async () => {
    stubFetch();
    await renderAndOpen("cash");
    await plaidButton();
    await closesWithX();
  });

  it("closesTheManualFormWhichHasABackArrow", async () => {
    stubFetch({ plaidConfigured: false });
    await renderAndOpen(undefined, { chooseType: "all" });
    await userEvent.click(await screen.findByRole("button", { name: /^Cash/ }));
    await screen.findByLabelText("Type");
    expect(screen.getByRole("button", { name: "Back" })).toHaveTextContent("");
    await closesWithX();
  });

  it("closesTheAssetDialog", async () => {
    stubFetch();
    await renderAndOpen(undefined, { chooseType: "all" });
    await userEvent.click(
      await screen.findByRole("button", { name: /^Property/ }),
    );
    await screen.findByRole("heading", { name: "Add an asset" });
    await closesWithX();
  });
});
