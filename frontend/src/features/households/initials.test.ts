import { describe, expect, it } from "vitest";
import { householdInitials } from "@/features/households/initials";

describe("householdInitials", () => {
  it("takes the first letter of the first two words", () => {
    expect(householdInitials("Owner's household")).toBe("OH");
    expect(householdInitials("Rivera family home")).toBe("RF");
  });

  it("takes two letters from a single word", () => {
    expect(householdInitials("Parents")).toBe("PA");
  });

  it("uppercases and ignores extra spaces", () => {
    expect(householdInitials("  lake   house ")).toBe("LH");
  });

  it("keeps a whole emoji or accented letter rather than half of one", () => {
    expect(householdInitials("🏡 Beach")).toBe("🏡B");
    expect(householdInitials("élan")).toBe("ÉL");
  });

  it("shows a placeholder for an empty name", () => {
    expect(householdInitials("")).toBe("?");
    expect(householdInitials("   ")).toBe("?");
  });
});
