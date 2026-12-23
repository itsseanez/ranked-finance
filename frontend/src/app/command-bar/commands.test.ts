import { describe, expect, it } from "vitest";
import { commands, matchCommands, rank } from "./commands";
import type { CommandContext } from "./commands";

const admin: CommandContext = { role: "admin", householdCount: 1 };
const names = (ctx: CommandContext, prefix = "/") =>
  matchCommands(prefix, ctx).map((c) => c.name);

describe("commands", () => {
  it("slashListsVisibleCommandsInOrder", () => {
    expect(names({ role: "admin", householdCount: 2 })).toEqual([
      "/transactions",
      "/accounts",
      "/go",
      "/merchant",
      "/category",
      "/report",
      "/review",
      "/add",
      "/invite",
      "/household",
      "/theme",
    ]);
  });

  it("prefixNarrowsTheList", () => {
    expect(names(admin, "/tr")).toEqual(["/transactions"]);
  });

  it("guestsDoNotSeeEditingCommands", () => {
    const list = names({ role: "guest", householdCount: 1 });
    expect(list).not.toContain("/review");
    expect(list).not.toContain("/add");
    expect(list).not.toContain("/invite");
    expect(list).toContain("/transactions");
  });

  it("invitesOnlyForAdmins", () => {
    expect(names({ role: "member", householdCount: 1 })).not.toContain(
      "/invite",
    );
    expect(names(admin)).toContain("/invite");
  });

  it("householdOnlyWithTwoOrMore", () => {
    expect(names({ role: "admin", householdCount: 1 })).not.toContain(
      "/household",
    );
    expect(names({ role: "guest", householdCount: 2 })).toContain("/household");
  });

  it("peopleInNoHouseholdSeeOnlyEveryoneCommands", () => {
    expect(names({ role: null, householdCount: 0 })).toEqual([
      "/transactions",
      "/accounts",
      "/go",
      "/merchant",
      "/category",
      "/report",
      "/theme",
    ]);
  });

  it("thereIsNoChatCommand", () => {
    expect(commands.map((c) => c.name)).not.toContain("/chat");
    expect(commands.map((c) => c.id as string)).not.toContain("chat");
  });
});

describe("rank", () => {
  const id = (s: string) => s;

  it("rankPutsPrefixMatchesFirst", () => {
    expect(rank(["Big Chase", "Chase", "Bank", "Chaser"], "ch", id)).toEqual([
      "Chase",
      "Chaser",
      "Big Chase",
    ]);
  });

  it("rankTreatsWildcardsLiterally", () => {
    expect(rank(["a.c", "abc", "a%c", "ab*"], ".", id)).toEqual(["a.c"]);
    expect(rank(["abc", "a*c"], "*", id)).toEqual(["a*c"]);
    expect(rank(["abc", "a%c"], "%", id)).toEqual(["a%c"]);
  });

  it("rankIsCaseInsensitiveAndKeepsEverythingForAnEmptyQuery", () => {
    expect(rank(["Zed", "ab"], "AB", id)).toEqual(["ab"]);
    expect(rank(["b", "a"], "", id)).toEqual(["b", "a"]);
  });
});
