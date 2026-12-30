import { describe, expect, it } from "vitest";
import { peerPartShows } from "@/features/reports/peer-part";

const base = {
  scope: "household" as const,
  alone: false,
  hasPrivateAccounts: false,
  hasFilters: false,
};

describe("peerPartShows", () => {
  it("householdNoFilters", () => {
    expect(peerPartShows(base)).toBe(true);
  });

  it("householdWithMerchantFilter", () => {
    expect(peerPartShows({ ...base, hasFilters: true })).toBe(false);
  });

  it("justMeHides", () => {
    expect(peerPartShows({ ...base, scope: "me" })).toBe(false);
  });

  it("aloneWithoutPrivateShows", () => {
    expect(peerPartShows({ ...base, scope: "me", alone: true })).toBe(true);
  });

  it("aloneWithPrivateHides", () => {
    expect(
      peerPartShows({
        ...base,
        scope: "me",
        alone: true,
        hasPrivateAccounts: true,
      }),
    ).toBe(false);
  });
});
