import { describe, expect, it } from "vitest";
import { householdInitials, personInitials } from "@/lib/initials";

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

describe("personInitials", () => {
  it("takes one letter from a single name", () => {
    expect(personInitials("Sam")).toBe("S");
    expect(personInitials("  élodie ")).toBe("É");
  });

  it("takes the first letters of the first and last names", () => {
    expect(personInitials("Alex Rivera")).toBe("AR");
    expect(personInitials("Mary Ann Smith")).toBe("MS");
  });

  it("shows a placeholder for an empty name", () => {
    expect(personInitials("")).toBe("?");
  });
});
