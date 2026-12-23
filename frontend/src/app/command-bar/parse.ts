import { commands, matchCommands } from "./commands";
import type { CommandContext, CommandId } from "./commands";

export type ParsedInput =
  | { kind: "empty" }
  | { kind: "text"; text: string }
  | { kind: "commandPrefix"; prefix: string }
  | { kind: "command"; command: CommandId; arg: string };

export type Suggestion = {
  kind:
    | "command"
    | "page"
    | "account"
    | "report"
    | "merchant"
    | "category"
    | "household"
    | "theme"
    | "addKind"
    | "transaction";
  id: string;
  label: string;
};

/**
 * Reads what was typed. A command needs a space after its name (`/accounts ch`), except one that takes no
 * argument, which counts once named in full (`/review`). With `ctx`, a command hidden from this person typed
 * in full stays a prefix, so nothing runs.
 */
export function parse(input: string, ctx?: CommandContext): ParsedInput {
  if (input.trim() === "") return { kind: "empty" };
  if (!input.startsWith("/")) return { kind: "text", text: input };

  const space = input.indexOf(" ");
  const word = space === -1 ? input : input.slice(0, space);
  const command = commands.find((c) => c.name === word.toLowerCase());
  if (!command || (ctx && !command.visible(ctx))) {
    return { kind: "commandPrefix", prefix: word };
  }
  if (space === -1) {
    return command.arg === null
      ? { kind: "command", command: command.id, arg: "" }
      : { kind: "commandPrefix", prefix: word };
  }
  return { kind: "command", command: command.id, arg: input.slice(space + 1) };
}

/**
 * Tab: finish the command name, or the argument from the highlighted suggestion; else leave the input
 * alone. With `ctx`, a command hidden from this person is never the one completed to.
 */
export function complete(
  input: string,
  highlighted: Suggestion | null,
  ctx?: CommandContext,
): string {
  const parsed = parse(input, ctx);
  if (parsed.kind === "commandPrefix") {
    const candidates = ctx
      ? matchCommands(parsed.prefix, ctx)
      : commands.filter((c) => c.name.startsWith(parsed.prefix.toLowerCase()));
    const name =
      highlighted?.kind === "command" ? highlighted.label : candidates[0]?.name;
    return name ? `${name} ` : input;
  }
  if (
    parsed.kind === "command" &&
    highlighted &&
    highlighted.kind !== "command"
  ) {
    const name = commands.find((c) => c.id === parsed.command)!.name;
    return `${name} ${highlighted.label}`;
  }
  return input;
}
