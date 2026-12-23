import { useState } from "react";
import { FormError } from "@/components/Field";
import { AccountMenu, type MenuAction } from "@/features/accounts/AccountMenu";
import {
  useReopenAccount,
  useUpdateAccount,
  type Account,
} from "@/features/accounts/api";
import { CloseAccountDialog } from "@/features/accounts/CloseAccountDialog";
import { DeleteAccountDialog } from "@/features/accounts/DeleteAccountDialog";
import { EditAccountDialog } from "@/features/accounts/EditAccountDialog";
import { messageFor } from "@/lib/errors";

function menuActions(account: Account): MenuAction[] {
  const actions: MenuAction[] =
    account.closedOn != null
      ? ["reopen"] // A closed account can't be changed until it's reopened.
      : [
          "rename",
          "editDetails",
          account.hidden ? "unhide" : "hide",
          "markClosed",
        ];
  // Any account can be deleted permanently, linked ones too (the server stops syncing them).
  actions.push("delete");
  return actions;
}

type Dialog = "rename" | "editDetails" | "markClosed" | "delete" | null;

/**
 * An account's ··· menu with the dialogs its actions open and an inline error when hide, unhide
 * or reopen fails. Used on Account detail and on the rows of Settings, Accounts.
 */
export function AccountMenuActions({
  account,
  onDeleted,
}: {
  account: Account;
  /** Called after the account is deleted: a page about this account has nothing left to show. */
  onDeleted?: () => void;
}) {
  const [dialog, setDialog] = useState<Dialog>(null);
  const update = useUpdateAccount();
  const reopen = useReopenAccount();
  const error = update.error ?? reopen.error;

  const onSelect = (action: MenuAction) => {
    if (!account.id) return;
    if (action === "hide" || action === "unhide")
      update.mutate({
        id: account.id,
        changes: { hidden: action === "hide" },
      });
    else if (action === "reopen") reopen.mutate(account.id);
    else setDialog(action);
  };

  return (
    <>
      <AccountMenu
        accountName={account.name ?? ""}
        actions={menuActions(account)}
        onSelect={onSelect}
      />
      {error && (
        <div className="basis-full">
          <FormError message={messageFor(error)} />
        </div>
      )}
      {(dialog === "rename" || dialog === "editDetails") && (
        <EditAccountDialog
          account={account}
          mode={dialog === "rename" ? "rename" : "details"}
          onClose={() => setDialog(null)}
        />
      )}
      {dialog === "markClosed" && (
        <CloseAccountDialog account={account} onClose={() => setDialog(null)} />
      )}
      {dialog === "delete" && (
        <DeleteAccountDialog
          account={account}
          onClose={() => setDialog(null)}
          onDeleted={onDeleted}
        />
      )}
    </>
  );
}
