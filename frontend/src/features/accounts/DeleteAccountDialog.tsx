import { useState } from "react";
import { useDeleteAccount, type Account } from "@/features/accounts/api";
import { FormError } from "@/components/Field";
import { dangerButton, secondaryButton } from "@/components/styles";
import { Modal } from "@/components/Modal";
import { text } from "@/features/accounts/text";
import { messageFor } from "@/lib/errors";

/** Confirms deleting an account. The menu offers this only when the account has no history. */
export function DeleteAccountDialog({
  account,
  onClose,
  onDeleted,
}: {
  account: Account;
  onClose: () => void;
  /** Called after a successful delete, for a page that only existed for this account. */
  onDeleted?: () => void;
}) {
  const [error, setError] = useState<string | null>(null);
  const remove = useDeleteAccount();

  const onConfirm = () => {
    if (!account.id) return;
    remove.mutate(account.id, {
      onSuccess: () => {
        onClose();
        onDeleted?.();
      },
      onError: (e) => setError(messageFor(e)),
    });
  };

  return (
    <Modal title={text.remove.title(account.name ?? "")} onClose={onClose}>
      <p className="text-sm text-ink/70">{text.remove.body}</p>
      <FormError message={error} />
      <div className="mt-6 flex justify-end gap-3">
        <button type="button" className={secondaryButton} onClick={onClose}>
          {text.form.cancel}
        </button>
        <button
          type="button"
          className={dangerButton}
          disabled={remove.isPending}
          onClick={onConfirm}
        >
          {text.remove.confirm}
        </button>
      </div>
    </Modal>
  );
}
