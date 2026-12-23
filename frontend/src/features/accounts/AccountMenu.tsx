import { Menu } from "@/components/Menu";
import { text } from "@/features/accounts/text";

export type MenuAction =
  | "rename"
  | "editDetails"
  | "hide"
  | "unhide"
  | "markClosed"
  | "reopen"
  | "makePrivate"
  | "share"
  | "move"
  | "delete";

/** The ··· menu on an account row. */
export function AccountMenu({
  accountName,
  actions,
  onSelect,
}: {
  accountName: string;
  actions: MenuAction[];
  onSelect: (action: MenuAction) => void;
}) {
  return (
    <Menu
      label={text.menu.open(accountName)}
      items={actions.map((action) => ({
        id: action,
        label: text.menu[action],
        danger: action === "delete",
      }))}
      onSelect={onSelect}
    />
  );
}
