import { describe, expect, it } from "vitest";
import { pointIndexAt } from "@/features/home/chart-index";

describe("pointIndexAt", () => {
  // A 216px-wide chart with 8px of plot margin each side: three points at x = 8, 108, 208.
  it("findsThePointUnderTheFinger", () => {
    expect(pointIndexAt(8, 216, 3, 8)).toBe(0);
    expect(pointIndexAt(108, 216, 3, 8)).toBe(1);
    expect(pointIndexAt(208, 216, 3, 8)).toBe(2);
  });

  it("clampsPastEitherEdge", () => {
    expect(pointIndexAt(-50, 216, 3, 8)).toBe(0);
    expect(pointIndexAt(9999, 216, 3, 8)).toBe(2);
  });

  it("aSinglePointIsAlwaysThatPoint", () => {
    expect(pointIndexAt(100, 216, 1, 8)).toBe(0);
  });
});
