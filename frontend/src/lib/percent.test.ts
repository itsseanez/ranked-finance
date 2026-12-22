import { describe, expect, it } from "vitest";
import { formatPercent } from "@/lib/percent";

describe("formatPercent", () => {
  it("formatsPercentWithOneDecimalAndNoPlus", () => {
    expect(formatPercent("-24.0", "en-US")).toBe("-24.0%");
    expect(formatPercent("12.3", "en-US")).toBe("12.3%");
    expect(formatPercent("0.0", "en-US")).toBe("0.0%");
  });
});
