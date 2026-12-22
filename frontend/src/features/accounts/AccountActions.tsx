import { Eye, TriangleAlert } from "lucide-react";
import { useId, useState } from "react";
import { FormError } from "@/components/Field";
import { badge, smallButton } from "@/components/styles";
import { AccountMenu, type MenuAction } from "@/features/accounts/AccountMenu";
import {
  useReopenAccount,
  useSameAs,
  useUpdateAccount,
  type Account,
} from "@/features/accounts/api";
import { CloseAccountDialog } from "@/features/accounts/CloseAccountDialog";
import { DeleteAccountDialog } from "@/features/accounts/DeleteAccountDialog";
import { EditAccountDialog } from "@/features/accounts/EditAccountDialog";
import { ManualBalanceForm } from "@/features/accounts/ManualBalanceForm";
import { text } from "@/features/accounts/text";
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
  // A linked account is hidden or disconnected instead: deleting it would only bring it back at
  // the next sync without its history.
  if (account.canDelete && account.source !== "provider")
    actions.push("delete");
  return actions;
}

type Dialog = "rename" | "editDetails" | "apr" | "markClosed" | "delete" | null;

/**
 * Everything you can do to one account: its ··· menu, the balance form of a hand-entered account,
 * the "same account?" question, the APR prompt, and the dialogs they open.
 */
export function AccountActions({
  account,
  onDeleted,
}: {
  account: Account;
  /** Called after the account is deleted: a page about this account has nothing left to show. */
  onDeleted?: () => void;
}) {
  const [dialog, setDialog] = useState<Dialog>(null);
  const questionId = useId();
  const update = useUpdateAccount();
  const reopen = useReopenAccount();
  const sameAs = useSameAs();
  const name = account.name ?? "";
  const closed = account.closedOn != null;
  const hidden = account.hidden === true;
  const editable = account.source === "manual" && !closed;
  const duplicate = closed ? undefined : account.possibleDuplicate;
  const error = update.error ?? reopen.error ?? sameAs.error;

  const answerSame = (manualAccountId: string | null) =>
    account.id && sameAs.mutate({ id: account.id, manualAccountId });

  const setHidden = (value: boolean) =>
    account.id && update.mutate({ id: account.id, changes: { hidden: value } });

  const onSelect = (action: MenuAction) => {
    if (!account.id) return;
    if (action === "hide" || action === "unhide") setHidden(action === "hide");
    else if (action === "reopen") reopen.mutate(account.id);
    else setDialog(action);
  };

  return (
    <div className="flex flex-wrap items-center gap-x-4 gap-y-3">
      {duplicate && (
        <div className="flex basis-full flex-wrap items-center gap-2">
          <span id={questionId} className="text-[13px] font-medium text-warn">
            {text.card.sameQuestion(duplicate.name ?? "")}
          </span>
          <button
            type="button"
            className={smallButton}
            disabled={sameAs.isPending}
            aria-describedby={questionId}
            onClick={() => answerSame(duplicate.id ?? null)}
          >
            {text.card.yes}
          </button>
          <button
            type="button"
            className={smallButton}
            disabled={sameAs.isPending}
            aria-describedby={questionId}
            onClick={() => answerSame(null)}
          >
            {text.card.no}
          </button>
        </div>
      )}
      {account.needsApr && !closed && (
        <button
          type="button"
          aria-label={text.card.enterAprFor(name)}
          onClick={() => setDialog("apr")}
          className={`${badge} border-warn bg-card text-warn hover:bg-ink/5 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent`}
        >
          <TriangleAlert className="size-3" aria-hidden />
          {text.card.enterApr}
        </button>
      )}
      {editable && <ManualBalanceForm account={account} />}
      <div className="flex items-center gap-2">
        {hidden && !closed && (
          <button
            type="button"
            aria-label={text.card.unhideAccount(name)}
            onClick={() => setHidden(false)}
            className="grid size-11 place-items-center rounded-xl border border-line bg-card text-ink/70 hover:bg-ink/5 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent"
          >
            <Eye className="size-4" aria-hidden />
          </button>
        )}
        <AccountMenu
          accountName={name}
          actions={menuActions(account)}
          onSelect={onSelect}
        />
      </div>
      {error && (
        <div className="basis-full">
          <FormError message={messageFor(error)} />
        </div>
      )}

      {(dialog === "rename" ||
        dialog === "editDetails" ||
        dialog === "apr") && (
        <EditAccountDialog
          account={account}
          mode={
            dialog === "rename"
              ? "rename"
              : dialog === "apr"
                ? "apr"
                : "details"
          }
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
    </div>
  );
}
