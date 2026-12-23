import { commandText } from "./text";

export type CommandId =
  | "transactions"
  | "accounts"
  | "go"
  | "merchant"
  | "category"
  | "report"
  | "review"
  | "add"
  | "invite"
  | "household"
  | "theme";

export type CommandContext = {
  role: "admin" | "member" | "guest" | null;
  householdCount: number;
};

export type Command = {
  id: CommandId;
  name: string;
  arg: string | null;
  description: string;
  visible: (ctx: CommandContext) => boolean;
};

const everyone = () => true;
const editors = (ctx: CommandContext) =>
  ctx.role === "admin" || ctx.role === "member";
const admins = (ctx: CommandContext) => ctx.role === "admin";
const manyHouseholds = (ctx: CommandContext) => ctx.householdCount >= 2;

function define(id: CommandId, visible: Command["visible"]): Command {
  const { arg, description } = commandText[id];
  return { id, name: `/${id}`, arg, description, visible };
}

export const commands: Command[] = [
  define("transactions", everyone),
  define("accounts", everyone),
  define("go", everyone),
  define("merchant", everyone),
  define("category", everyone),
  define("report", everyone),
  define("review", editors),
  define("add", editors),
  define("invite", admins),
  define("household", manyHouseholds),
  define("theme", everyone),
];

export function matchCommands(prefix: string, ctx: CommandContext): Command[] {
  const p = prefix.toLowerCase();
  return commands.filter((c) => c.visible(ctx) && c.name.startsWith(p));
}

/** Prefix matches first, then substring matches, each in original order. Literal, case-insensitive. */
export function rank<T>(
  items: T[],
  query: string,
  label: (t: T) => string,
): T[] {
  const q = query.toLowerCase();
  if (q === "") return [...items];
  const starts: T[] = [];
  const contains: T[] = [];
  for (const item of items) {
    const text = label(item).toLowerCase();
    if (text.startsWith(q)) starts.push(item);
    else if (text.includes(q)) contains.push(item);
  }
  return [...starts, ...contains];
}
