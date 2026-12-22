import { describe, expect, it } from "vitest";
import {
  parseAccountsFilter,
  withAccountsFilter,
  withoutAdd,
} from "@/features/accounts/accounts-filter";

describe("accounts type filter in the URL", () => {
  it("defaultsToNull", () => {
    expect(parseAccountsFilter(new URLSearchParams())).toBeNull();
  });

  it("anUnknownValueIsNull", () => {
    expect(parseAccountsFilter(new URLSearchParams("type=boats"))).toBeNull();
    expect(
      parseAccountsFilter(new URLSearchParams("type=liabilities")),
    ).toBeNull();
  });

  it("readsAGroupKey", () => {
    expect(parseAccountsFilter(new URLSearchParams("type=loans"))).toBe(
      "loans",
    );
  });

  it("writingNullRemovesType", () => {
    expect(
      withAccountsFilter(new URLSearchParams("type=loans"), null).toString(),
    ).toBe("");
  });

  it("writingKeepsOtherParams", () => {
    expect(
      withAccountsFilter(
        new URLSearchParams("q=x&type=cash"),
        "loans",
      ).toString(),
    ).toBe("q=x&type=loans");
  });

  it("dropsOnlyTheOneTimeAddParameter", () => {
    expect(
      withoutAdd(new URLSearchParams("type=loans&add=cash")).toString(),
    ).toBe("type=loans");
  });
});
