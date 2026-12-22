import { describe, expect, it } from "vitest";
import {
  parseAccountsView,
  withAccountsView,
  withoutAdd,
} from "@/features/accounts/accounts-view";

describe("accounts view in the URL", () => {
  it("defaults to by type and ignores unknown values", () => {
    expect(parseAccountsView(new URLSearchParams())).toBe("type");
    expect(parseAccountsView(new URLSearchParams("view=list"))).toBe("type");
    expect(parseAccountsView(new URLSearchParams("view=bank"))).toBe("bank");
  });

  it("opens by bank for a link to one account's settings row", () => {
    expect(parseAccountsView(new URLSearchParams("account=a2"))).toBe("bank");
  });

  it("writes bank and leaves type, the default, out", () => {
    expect(withAccountsView(new URLSearchParams(), "bank").toString()).toBe(
      "view=bank",
    );
    expect(
      withAccountsView(new URLSearchParams("view=bank"), "type").toString(),
    ).toBe("");
  });

  it("drops only the one-time add parameter, keeping the view", () => {
    expect(
      withoutAdd(new URLSearchParams("view=bank&add=cash")).toString(),
    ).toBe("view=bank");
  });
});
