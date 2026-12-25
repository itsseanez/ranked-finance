import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { render, screen } from "@testing-library/react";
import { describe, expect, it } from "vitest";
import { AssetsSection } from "@/features/reports/AssetsSection";
import { fullPeers } from "@/features/reports/peers-fixture";
import type { PeersView } from "@/lib/peers";
import { peersQueryKey } from "@/lib/query-keys";

function renderAssets(view: PeersView) {
  const client = new QueryClient({
    defaultOptions: { queries: { retry: false, staleTime: Infinity } },
  });
  client.setQueryData(peersQueryKey, view);
  render(
    <QueryClientProvider client={client}>
      <AssetsSection />
    </QueryClientProvider>,
  );
}

describe("AssetsSection", () => {
  it("assetRowsAreStrips", () => {
    renderAssets(fullPeers());
    const cash = screen
      .getAllByRole("listitem")
      // The donut's legend also lists Cash; the strip row is the one that says "You".
      .find((li) => /^Cash.*You /.test(li.textContent ?? ""));
    expect(cash).toHaveTextContent(
      "You $20,000; median $8,000; 10th $0, 90th $95,000",
    );
  });
});
