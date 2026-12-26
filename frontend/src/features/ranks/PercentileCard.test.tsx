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

describe("PercentileCard strip", () => {
  it("whereYouStandHasTheStrip", () => {
    render(
      <PercentileCard
        id="net-worth"
        title="Net worth"
        what="net worth"
        view={{
          percentile: 68,
          mine: "292605.00",
          low: "4800.00",
          median: "135000.00",
          high: "1200000.00",
          currency: "USD",
          source: "SCF",
          surveyYear: 2022,
        }}
      />,
    );
    expect(document.body).toHaveTextContent(
      "You're at $292,605. The median is $135,000, the 10th percentile is $4,800 and the 90th is $1,200,000.",
    );
    // The sentence stays.
    expect(document.body).toHaveTextContent(/net worth/i);
  });
});

describe("PercentileCard curve", () => {
  const view = {
    percentile: 68,
    mine: "292605.00",
    low: "4800.00",
    median: "135000.00",
    high: "1200000.00",
    currency: "USD",
    source: "SCF",
    surveyYear: 2022,
  };
  const cuts = Array.from({ length: 99 }, (_, i) =>
    (150 * (i + 1) ** 2).toFixed(2),
  );
  const words =
    "You're at $292,605. The median is $135,000, the 10th percentile is $4,800 and the 90th is $1,200,000.";

  it("curveRowsDrawTheCurve", () => {
    const { container } = render(
      <PercentileCard
        id="net-worth"
        title="Net worth"
        what="net worth"
        view={{ ...view, cuts }}
      />,
    );
    expect(container.querySelector("[data-peer-curve]")).not.toBeNull();
    expect(container).toHaveTextContent(words);
  });

  it("noCutsDrawNoCurve", () => {
    const { container } = render(
      <PercentileCard
        id="net-worth"
        title="Net worth"
        what="net worth"
        view={view}
      />,
    );
    expect(container.querySelector("[data-peer-curve]")).toBeNull();
    expect(container).toHaveTextContent(words);
  });
});
