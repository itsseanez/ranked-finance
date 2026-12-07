import { render, screen } from "@testing-library/react";
import { MemoryRouter } from "react-router";
import { describe, expect, it } from "vitest";
import { RankBadge } from "@/features/home/RankBadge";
import type { RanksView } from "@/lib/ranks";

const view: RanksView = {
  rank: "silver",
  currency: "USD",
  ladder: [
    { key: "silver", name: "Silver", state: "reached" },
    {
      key: "gold",
      name: "Gold",
      state: "in_progress",
      progress: {
        kind: "target",
        current: "8400.00",
        target: "10000.00",
        percent: 84,
      },
    },
  ],
};

describe("RankBadge", () => {
  // A label that replaces the visible words fails voice control ("click Silver") and hides the
  // rank from screen readers, so the link is named by what it shows.
  it("isNamedByItsVisibleWords", () => {
    render(
      <MemoryRouter>
        <RankBadge view={view} />
      </MemoryRouter>,
    );
    expect(screen.getByRole("link")).toHaveAccessibleName(
      /Silver.*84% to Gold/,
    );
  });
});
