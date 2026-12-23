import { useState, type FormEvent } from "react";
import { Field, FormError } from "@/components/Field";
import { Modal } from "@/components/Modal";
import { inputClass, primaryButton } from "@/components/styles";
import { useMoveAccount, type Account } from "@/features/accounts/api";
import { text } from "@/features/accounts/text";
import { detailedMessageFor } from "@/lib/errors";
import type { HouseholdMembership } from "@/lib/me";

/**
 * Moves your account to another household you belong to. The account leaves this household, so
 * `onMoved` takes the page somewhere that still exists. A 409 names what here still relies on it.
 */
export function MoveAccountDialog({
  account,
  targets,
  onClose,
  onMoved,
}: {
  account: Account;
  /** The households it can go to: yours, as admin or member, other than this one. */
  targets: HouseholdMembership[];
  onClose: () => void;
  onMoved?: () => void;
}) {
  const [householdId, setHouseholdId] = useState(targets[0]?.id ?? "");
  const move = useMoveAccount({ onMoved });
  const t = text.move;

  const onSubmit = (event: FormEvent) => {
    event.preventDefault();
    if (!account.id || !householdId) return;
    move.mutate({ id: account.id, householdId }, { onSuccess: onClose });
  };

  return (
    <Modal
      title={t.title(account.name ?? "")}
      onClose={onClose}
      hints={{ enter: t.enterHint }}
    >
      <form noValidate onSubmit={onSubmit} className="flex flex-col gap-4">
        <p className="text-sm text-ink/70">{t.body}</p>
        <Field label={t.household}>
          {(props) => (
            <select
              {...props}
              className={inputClass}
              value={householdId}
              onChange={(e) => setHouseholdId(e.target.value)}
            >
              {targets.map((h) => (
                <option key={h.id} value={h.id}>
                  {h.name}
                </option>
              ))}
            </select>
          )}
        </Field>
        <FormError
          message={move.isError ? detailedMessageFor(move.error) : null}
        />
        <div className="mt-2">
          <button
            type="submit"
            className={`${primaryButton} w-full`}
            data-autofocus
            disabled={move.isPending || !householdId}
          >
            {t.confirm}
          </button>
        </div>
      </form>
    </Modal>
  );
}
