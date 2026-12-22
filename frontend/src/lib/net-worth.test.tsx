import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { renderHook, waitFor } from "@testing-library/react";
import type { ReactNode } from "react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { useNetWorth } from "@/lib/net-worth";

afterEach(() => {
  vi.unstubAllGlobals();
});

describe("useNetWorth", () => {
  it("homeAndAccountsShareOneNetWorthQuery", async () => {
    const fetch = vi.fn(async () =>
      Response.json({ total: "10.00", currency: "USD", groups: [] }),
    );
    vi.stubGlobal("fetch", fetch);
    const client = new QueryClient();
    const wrapper = ({ children }: { children: ReactNode }) => (
      <QueryClientProvider client={client}>{children}</QueryClientProvider>
    );

    // Home's card and the accounts views each call the hook under the one client.
    const { result } = renderHook(
      () => [useNetWorth(), useNetWorth()] as const,
      { wrapper },
    );

    await waitFor(() => expect(result.current[0].isSuccess).toBe(true));
    expect(result.current[1].data).toEqual(result.current[0].data);
    expect(fetch).toHaveBeenCalledTimes(1);
    expect(fetch.mock.calls[0]).toEqual([
      "/api/v1/net-worth",
      expect.anything(),
    ]);
  });
});
