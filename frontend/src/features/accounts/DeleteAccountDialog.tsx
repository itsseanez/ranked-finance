import { useId, useState, type FormEvent } from "react";
import { useDeleteAccount, type Account } from "@/features/accounts/api";
import { Field, FormError } from "@/components/Field";
import { dangerButton, inputClass } from "@/components/styles";
import { Modal } from "@/components/Modal";
import { text } from "@/features/accounts/text";
import { messageFor } from "@/lib/errors";

/**
 * Confirms deleting an account for good. The button stays off until the account's name is typed
 * exactly (case matters, surrounding spaces and how an accent is encoded don't).
 */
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
  const [typed, setTyped] = useState("");
  const [error, setError] = useState<string | null>(null);
  const remove = useDeleteAccount({
    onDeleted: () => {
      onClose();
      onDeleted?.();
    },
  });
  const warningId = useId();
  const name = account.name ?? "";
  const linked = account.source === "provider";
  // NFC folds "E" plus a combining accent into "É", so a name stored either way matches what's typed.
  const wanted = name.trim().normalize("NFC");
  const matches = wanted !== "" && typed.trim().normalize("NFC") === wanted;

  const onSubmit = (event: FormEvent) => {
    event.preventDefault();
    if (!account.id || !matches) return;
    setError(null);
    remove.mutate(account.id, { onError: (e) => setError(messageFor(e)) });
  };

  const ranked = account.visibility !== "private";

  return (
    <Modal title={text.remove.title(name)} onClose={onClose}>
      <form noValidate onSubmit={onSubmit} className="flex flex-col gap-4">
        <p id={warningId} className="text-sm text-ink/70">
          {text.remove.body(name)}
          {ranked && ` ${text.remove.ranks}`}
          {ranked && !account.closedOn && ` ${text.remove.closeInstead}`}
          {linked && ` ${text.remove.linked(account.institutionName ?? "")}`}
        </p>
        <Field label={text.remove.confirmLabel(name)}>
          {(props) => (
            <input
              {...props}
              className={inputClass}
              value={typed}
              onChange={(e) => setTyped(e.target.value)}
              aria-describedby={warningId}
              autoComplete="off"
              data-autofocus
            />
          )}
        </Field>
        <FormError message={error} />
        <button
          type="submit"
          className={`${dangerButton} w-full`}
          disabled={!matches || remove.isPending}
        >
          {text.remove.confirm}
        </button>
      </form>
    </Modal>
  );
}
