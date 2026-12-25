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
      "You're at $20,000. The median is $8,000, the 10th percentile is $0 and the 90th is $95,000.",
    );
  });
});
