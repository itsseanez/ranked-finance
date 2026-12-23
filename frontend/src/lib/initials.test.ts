import { describe, expect, it } from "vitest";
import { initials } from "@/lib/initials";

describe("initials", () => {
  it("takes the first letter of the first two words", () => {
    expect(initials("Owner's household")).toBe("OH");
    expect(initials("Rivera family home")).toBe("RF");
  });

  it("takes two letters from a single word", () => {
    expect(initials("Parents")).toBe("PA");
  });

  it("uppercases and ignores extra spaces", () => {
    expect(initials("  lake   house ")).toBe("LH");
  });

  it("keeps a whole emoji or accented letter rather than half of one", () => {
    expect(initials("🏡 Beach")).toBe("🏡B");
    expect(initials("élan")).toBe("ÉL");
  });

  it("shows a placeholder for an empty name", () => {
    expect(initials("")).toBe("?");
    expect(initials("   ")).toBe("?");
  });
});
