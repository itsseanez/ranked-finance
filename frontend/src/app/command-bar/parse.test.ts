import { describe, expect, it } from "vitest";
import { complete, parse } from "./parse";
import type { Suggestion } from "./parse";

describe("parse", () => {
  it("parseRecognisesCommandAndArgument", () => {
    expect(parse("/accounts ch")).toEqual({
      kind: "command",
      command: "accounts",
      arg: "ch",
    });
    expect(parse("/accounts ")).toEqual({
      kind: "command",
      command: "accounts",
      arg: "",
    });
  });

  it("commandsWithoutAnArgumentAreCommandsOnceNamedInFull", () => {
    expect(parse("/review")).toEqual({
      kind: "command",
      command: "review",
      arg: "",
    });
  });

  it("commandsWithAnArgumentStayAPrefixUntilASpaceIsTyped", () => {
    expect(parse("/transactions")).toEqual({
      kind: "commandPrefix",
      prefix: "/transactions",
    });
  });

  it("unknownCommandStaysAPrefix", () => {
    expect(parse("/zzz foo")).toEqual({
      kind: "commandPrefix",
      prefix: "/zzz",
    });
    expect(parse("/tr")).toEqual({ kind: "commandPrefix", prefix: "/tr" });
    expect(parse("/")).toEqual({ kind: "commandPrefix", prefix: "/" });
  });

  it("aHiddenCommandTypedInFullStaysAPrefix", () => {
    const guest = { role: "guest", householdCount: 1 } as const;
    expect(parse("/invite", guest)).toEqual({
      kind: "commandPrefix",
      prefix: "/invite",
    });
    expect(parse("/add chase", guest)).toEqual({
      kind: "commandPrefix",
      prefix: "/add",
    });
    expect(parse("/add chase", { role: "admin", householdCount: 1 }).kind).toBe(
      "command",
    );
  });

  it("backspacingPastTheSlashIsText", () => {
    expect(parse("tr")).toEqual({ kind: "text", text: "tr" });
    expect(parse("")).toEqual({ kind: "empty" });
    expect(parse("   ")).toEqual({ kind: "empty" });
  });
});

describe("complete", () => {
  const sug = (kind: Suggestion["kind"], label: string): Suggestion => ({
    kind,
    id: label,
    label,
  });

  it("tabCompletesTheCommand", () => {
    expect(complete("/tr", null)).toBe("/transactions ");
    expect(complete("/tr", sug("command", "/theme"))).toBe("/theme ");
  });

  it("tabCompletesTheArgumentToTheHighlightedSuggestion", () => {
    expect(complete("/accounts ch", sug("account", "Chase checking"))).toBe(
      "/accounts Chase checking",
    );
  });

  it("tabLeavesOtherInputAlone", () => {
    expect(complete("hello", sug("transaction", "x"))).toBe("hello");
    expect(complete("/accounts ch", null)).toBe("/accounts ch");
    expect(complete("/zzz", null)).toBe("/zzz");
  });

  it("tabNeverCompletesToACommandHiddenFromThePerson", () => {
    const guest = { role: "guest", householdCount: 1 } as const;
    expect(complete("/in", null, guest)).toBe("/in");
    expect(complete("/a", null, guest)).toBe("/accounts ");
    expect(complete("/in", null, { role: "admin", householdCount: 1 })).toBe(
      "/invite ",
    );
  });
});
