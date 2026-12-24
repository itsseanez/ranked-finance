import { render, screen } from "@testing-library/react";
import { describe, expect, it } from "vitest";
import { PercentileCard } from "@/features/ranks/PercentileCard";

// jsdom has no layout, so this pins the structure that keeps the hidden table from widening the
// page: a table ignores sr-only's 1px width, so the clipped box must be a block around it.
describe("PercentileCard hidden data table", () => {
  it("is reachable by name, and only its wrapper is visually hidden", () => {
    render(
      <PercentileCard
        id="net-worth"
        title="Net worth"
        what="net worth"
        view={{
          percentile: 41,
          median: "120000.00",
          currency: "USD",
          source: "SCF",
          surveyYear: 2022,
        }}
      />,
    );
    const table = screen.getByRole("table", {
      name: /net worth compared with other households/i,
    });
    expect(table).not.toHaveClass("sr-only");
    expect(table.parentElement).toHaveClass("sr-only");
  });
});
