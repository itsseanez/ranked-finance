import { useState } from "react";
import { FormError } from "@/components/Field";
import { AccountMenu, type MenuAction } from "@/features/accounts/AccountMenu";
import {
  useReopenAccount,
  useSetVisibility,
  useUpdateAccount,
  type Account,
} from "@/features/accounts/api";
import { CloseAccountDialog } from "@/features/accounts/CloseAccountDialog";
import { DeleteAccountDialog } from "@/features/accounts/DeleteAccountDialog";
import { EditAccountDialog } from "@/features/accounts/EditAccountDialog";
import { MoveAccountDialog } from "@/features/accounts/MoveAccountDialog";
import { useCanEdit } from "@/lib/can-edit";
import { detailedMessageFor } from "@/lib/errors";
import { moveTargets, useMe } from "@/lib/me";

function menuActions(account: Account, canMove: boolean): MenuAction[] {
  const actions: MenuAction[] =
    account.closedOn != null
      ? ["reopen"] // A closed account can't be changed until it's reopened.
      : [
          "rename",
          "editDetails",
          account.hidden ? "unhide" : "hide",
          "markClosed",
        ];
  // Only the owner decides who sees an account, and where it lives.
  if (account.ownedByYou && account.closedOn == null) {
    actions.push(account.visibility === "private" ? "share" : "makePrivate");
    if (canMove) actions.push("move");
  }
  // Any account can be deleted permanently, linked ones too (the server stops syncing them).
  actions.push("delete");
  return actions;
}

type Dialog =
  "rename" | "editDetails" | "markClosed" | "move" | "delete" | null;

/**
 * An account's ··· menu with the dialogs its actions open and an inline error when hide, unhide
 * or reopen fails. Used on Account detail and on the rows of Settings, Accounts.
 */
export function AccountMenuActions({
  account,
  onDeleted,
}: {
  account: Account;
  /**
   * Called after the account is deleted or moved to another household: a page about this account
   * has nothing left to show.
   */
  onDeleted?: () => void;
}) {
  const [dialog, setDialog] = useState<Dialog>(null);
  const update = useUpdateAccount();
  const reopen = useReopenAccount();
  const visibility = useSetVisibility();
  const targets = moveTargets(useMe().data);
  // A guest sees no menu at all: everything in it changes the account.
  const canEdit = useCanEdit();
  const error = update.error ?? reopen.error ?? visibility.error;

  const onSelect = (action: MenuAction) => {
    if (!account.id) return;
    if (action === "hide" || action === "unhide")
      update.mutate({
        id: account.id,
        changes: { hidden: action === "hide" },
      });
    else if (action === "reopen") reopen.mutate(account.id);
    else if (action === "makePrivate" || action === "share")
      visibility.mutate({
        id: account.id,
        visibility: action === "makePrivate" ? "private" : "shared",
      });
    else setDialog(action);
  };

  if (!canEdit) return null;
  return (
    <>
      <AccountMenu
        accountName={account.name ?? ""}
        actions={menuActions(account, targets.length > 0)}
        onSelect={onSelect}
      />
      {error && (
        <div className="basis-full">
          {/* account_in_use names what holds the account (the emergency fund, a goal…). */}
          <FormError message={detailedMessageFor(error)} />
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
      {dialog === "move" && (
        <MoveAccountDialog
          account={account}
          targets={targets}
          onClose={() => setDialog(null)}
          onMoved={onDeleted}
        />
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
