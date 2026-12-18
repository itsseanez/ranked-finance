import { render, screen } from "@testing-library/react";
import userEvent from "@testing-library/user-event";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { EstimateToggle } from "@/features/ranks/EstimateToggle";
import type { EstimatesView } from "@/lib/ranks";

const estimates: EstimatesView = {
  chosen: "standard",
  options: [
    { view: "conservative", annualGrowth: "0.05" },
    { view: "standard", annualGrowth: "0.07" },
    { view: "generous", annualGrowth: "0.09" },
  ],
};

let puts: unknown[] = [];

beforeEach(() => {
  puts = [];
  // The CSRF cookie is already there, so apiFetch doesn't fetch /me first.
  document.cookie = "XSRF-TOKEN=test-token";
  // Every save hangs, so the first one is still in flight when the second click comes.
  vi.stubGlobal(
    "fetch",
    vi.fn((_input: RequestInfo | URL, init: RequestInit = {}) => {
      if ((init.method ?? "GET").toUpperCase() === "PUT") {
        puts.push(JSON.parse(String(init.body)));
      }
      return new Promise<Response>(() => {});
    }),
  );
});

afterEach(() => {
  vi.unstubAllGlobals();
  document.cookie = "XSRF-TOKEN=; expires=Thu, 01 Jan 1970 00:00:00 GMT";
});

describe("EstimateToggle", () => {
  // Two saves in flight could finish in either order and leave the server on the first choice.
  it("aSecondChoiceWhileSavingIsIgnored", async () => {
    const user = userEvent.setup();
    render(
      <QueryClientProvider client={new QueryClient()}>
        <EstimateToggle estimates={estimates} />
      </QueryClientProvider>,
    );

    await user.click(screen.getByRole("radio", { name: /Generous/ }));
    await user.click(screen.getByRole("radio", { name: /Conservative/ }));

    expect(puts).toEqual([{ estimateView: "generous" }]);
    expect(screen.getByRole("radio", { name: /Generous/ })).toBeChecked();
  });
});
