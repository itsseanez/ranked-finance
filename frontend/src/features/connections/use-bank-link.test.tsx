import { render, renderHook, screen, waitFor } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import type { ReactNode } from "react";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { useExchange } from "@/features/connections/api";
import { useBankLink } from "@/features/connections/use-bank-link";
import { errorMessages } from "@/lib/errors";
import { netWorthQueryKey } from "@/lib/query-keys";

// Link itself isn't under test: it never becomes ready, so it never opens.
vi.mock("react-plaid-link", () => ({
  usePlaidLink: () => ({ open: vi.fn(), ready: false, error: null }),
}));

const LINK_TOKEN = "/api/v1/connections/link-token";

let linkTokenPosts = 0;

function stubFetch(respond: () => Promise<Response> | Response) {
  vi.stubGlobal(
    "fetch",
    vi.fn(async (input: RequestInfo | URL, init: RequestInit = {}) => {
      const path = typeof input === "string" ? input : String(input);
      if (path === LINK_TOKEN && init.method === "POST") {
        linkTokenPosts += 1;
        return respond();
      }
      throw new Error(`Unexpected fetch: ${init.method ?? "GET"} ${path}`);
    }),
  );
}

function Harness() {
  const { start, busy, error, linkOpen, element } = useBankLink();
  return (
    <>
      <button type="button" onClick={() => start()}>
        start
      </button>
      <p data-testid="busy">{String(busy)}</p>
      <p data-testid="link-open">{String(linkOpen)}</p>
      <p data-testid="error">{error}</p>
      {element}
    </>
  );
}

function renderHarness() {
  render(
    <QueryClientProvider
      client={
        new QueryClient({ defaultOptions: { queries: { retry: false } } })
      }
    >
      <Harness />
    </QueryClientProvider>,
  );
}

beforeEach(() => {
  linkTokenPosts = 0;
  document.cookie = "XSRF-TOKEN=test-token";
});

afterEach(() => {
  vi.unstubAllGlobals();
  document.cookie = "XSRF-TOKEN=; expires=Thu, 01 Jan 1970 00:00:00 GMT";
});

describe("useBankLink", () => {
  it("bankLinkStartsOnce", async () => {
    let release: (r: Response) => void = () => {};
    stubFetch(() => new Promise<Response>((resolve) => (release = resolve)));
    renderHarness();

    await userEvent.click(screen.getByRole("button", { name: "start" }));
    await userEvent.click(screen.getByRole("button", { name: "start" }));

    expect(linkTokenPosts).toBe(1);
    expect(screen.getByTestId("busy")).toHaveTextContent("true");
    release(Response.json({ linkToken: "link-sandbox-1" }));
    await waitFor(() =>
      expect(screen.getByTestId("link-open")).toHaveTextContent("true"),
    );
  });

  it("linkTokenErrorIsReported", async () => {
    stubFetch(() =>
      Response.json({ error: "provider_unavailable" }, { status: 503 }),
    );
    renderHarness();

    await userEvent.click(screen.getByRole("button", { name: "start" }));

    await waitFor(() =>
      expect(screen.getByTestId("error")).toHaveTextContent(
        errorMessages.provider_unavailable,
      ),
    );
    expect(screen.getByTestId("busy")).toHaveTextContent("false");
    expect(screen.getByTestId("link-open")).toHaveTextContent("false");
  });

  it("linkOpensAfterTheTokenArrives", async () => {
    stubFetch(() => Response.json({ linkToken: "link-sandbox-1" }));
    renderHarness();

    await userEvent.click(screen.getByRole("button", { name: "start" }));

    await waitFor(() =>
      expect(screen.getByTestId("link-open")).toHaveTextContent("true"),
    );
  });

  it("exchangeRefreshesNetWorth", async () => {
    document.cookie = "XSRF-TOKEN=test-token";
    vi.stubGlobal(
      "fetch",
      vi.fn(async () => Response.json({ connection: {}, accounts: [] })),
    );
    const client = new QueryClient();
    const invalidate = vi.spyOn(client, "invalidateQueries");
    const wrapper = ({ children }: { children: ReactNode }) => (
      <QueryClientProvider client={client}>{children}</QueryClientProvider>
    );
    const { result } = renderHook(() => useExchange(), { wrapper });

    result.current.mutate({} as Parameters<typeof result.current.mutate>[0]);

    await waitFor(() =>
      expect(invalidate).toHaveBeenCalledWith({ queryKey: netWorthQueryKey }),
    );
  });
});
