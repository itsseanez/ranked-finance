import { act, render, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { AddAccountProvider } from "@/app/add-account/AddAccountProvider";
import { text as connectionsText } from "@/features/connections/text";
import { useAddAccount } from "@/lib/add-account";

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
      throw new Error(`Unexpected fetch: ${method} ${path}`);
    }),
  );
}

function Opener({ liability }: { liability?: "card" | "loan" }) {
  const open = useAddAccount();
  return (
    <button
      type="button"
      onClick={() => open("debt", liability ? { liability } : undefined)}
    >
      open
    </button>
  );
}

async function renderAndOpen(liability?: "card" | "loan") {
  render(
    <QueryClientProvider
      client={
        new QueryClient({ defaultOptions: { queries: { retry: false } } })
      }
    >
      <AddAccountProvider>
        <Opener liability={liability} />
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
  it("opensTitledForTheKind", async () => {
    stubFetch();
    await renderAndOpen();

    expect(
      await screen.findByRole("heading", { name: "Add a liability" }),
    ).toBeInTheDocument();
    expect(await plaidButton()).toBeInTheDocument();
    expect(
      screen.getByRole("button", { name: /Add manually/ }),
    ).toBeInTheDocument();
  });

  it("creditCardTitleAndPreset", async () => {
    stubFetch();
    await renderAndOpen("card");

    expect(
      await screen.findByRole("heading", { name: "Add a credit card" }),
    ).toBeInTheDocument();
    await userEvent.click(
      await screen.findByRole("button", { name: /Add manually/ }),
    );
    expect(await screen.findByLabelText("Type")).toHaveValue("debt");
    expect(screen.getByLabelText("Type of debt")).toHaveValue("card");
  });

  it("loanTitleLeavesTheDebtTypeToChoose", async () => {
    stubFetch();
    await renderAndOpen("loan");

    expect(
      await screen.findByRole("heading", { name: "Add a loan" }),
    ).toBeInTheDocument();
    await userEvent.click(
      await screen.findByRole("button", { name: /Add manually/ }),
    );
    expect(await screen.findByLabelText("Type of debt")).toHaveValue("");
  });

  it("manualOpensTheFormOnTheKind", async () => {
    stubFetch();
    await renderAndOpen();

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
    await renderAndOpen();

    expect(await screen.findByLabelText("Type")).toHaveValue("debt");
    expect(
      screen.queryByRole("button", { name: /Link with Plaid/ }),
    ).not.toBeInTheDocument();
    expect(linkTokenPosts).toBe(0);
  });

  it("linkTokenErrorShowsInThePopUp", async () => {
    stubFetch({ linkToken: () => new Response("{}", { status: 503 }) });
    await renderAndOpen();

    await userEvent.click(await plaidButton());

    const dialog = screen.getByRole("dialog");
    expect(await screen.findByRole("alert")).toBeInTheDocument();
    expect(dialog).toContainElement(screen.getByRole("alert"));
    await waitFor(async () => expect(await plaidButton()).toBeEnabled());
  });

  it("plaidOptionDisabledWhileLinking", async () => {
    stubFetch({ linkToken: () => new Promise<Response>(() => {}) });
    await renderAndOpen();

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
    await renderAndOpen();

    await userEvent.click(await plaidButton());

    await waitFor(() =>
      expect(
        screen.getByRole("button", { name: /Add manually/ }),
      ).toBeDisabled(),
    );
  });

  it("plaidDisabledAtTheItemLimit", async () => {
    stubFetch({ itemLimit: 10, itemsUsed: 10 });
    await renderAndOpen();

    await waitFor(async () => expect(await plaidButton()).toBeDisabled());
    expect(screen.getByText(connectionsText.limit.used(10, 10))).toBeVisible();
    expect(screen.getByRole("button", { name: /Add manually/ })).toBeEnabled();
  });

  it("linkErrorBringsThePopUpBack", async () => {
    linkReady = true;
    stubFetch();
    await renderAndOpen();

    await userEvent.click(await plaidButton());
    await waitFor(() =>
      expect(screen.queryByRole("dialog")).not.toBeInTheDocument(),
    );

    act(() => linkOptions?.onExit({ error_code: "INTERNAL_SERVER_ERROR" }));

    const dialog = await screen.findByRole("dialog");
    expect(
      screen.getByRole("heading", { name: "Add a liability" }),
    ).toBeInTheDocument();
    expect(dialog).toContainElement(screen.getByRole("alert"));
  });

  it("escapeCloses", async () => {
    stubFetch();
    await renderAndOpen();
    await plaidButton();

    await userEvent.keyboard("{Escape}");

    expect(screen.queryByRole("dialog")).not.toBeInTheDocument();
  });
});
