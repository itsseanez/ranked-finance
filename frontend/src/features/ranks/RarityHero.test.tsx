import { render, screen } from "@testing-library/react";
import { describe, expect, it } from "vitest";
import { RarityHero } from "@/features/ranks/RarityHero";
import type { RanksView } from "@/lib/ranks";

const keys = [
  "iron",
  "bronze",
  "silver",
  "gold",
  "platinum",
  "diamond",
  "master",
  "grandmaster",
  "legend",
];

describe("RarityHero at the top", () => {
  it("legendShowsEveryRankEarnedAndWhatItAffords", () => {
    const view: RanksView = {
      rank: "legend",
      currency: "USD",
      ladder: keys.map((key) => ({
        key,
        name: key.replace(/^./, (c) => c.toUpperCase()),
        state: "reached",
      })),
    };
    const { container } = render(<RarityHero view={view} peers={undefined} />);
    expect(screen.getByText("Every rank earned")).toBeInTheDocument();
    // The eight ranks below Legend, drawn as a row of insignia.
    expect(container.querySelectorAll("[data-earned] svg")).toHaveLength(8);
    expect(container).toHaveTextContent(
      "Your savings can now cover your expenses. Working is a choice.",
    );
  });
});
