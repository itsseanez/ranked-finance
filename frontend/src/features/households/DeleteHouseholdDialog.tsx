import { useState, type FormEvent } from "react";
import { Field, FormError } from "@/components/Field";
import { Modal } from "@/components/Modal";
import { dangerButton, inputClass } from "@/components/styles";
import { useDeleteHousehold } from "@/features/households/api";
import { text } from "@/features/households/text";
import { detailedMessageFor, fieldErrors } from "@/lib/errors";

const t = text.deleteHousehold;

/**
 * Deletes the household and everything in it, for its only member (an admin). The button works
 * only once its name is typed exactly, and the server checks the name again.
 */
export function DeleteHouseholdDialog({
  householdName,
  onClose,
}: {
  householdName: string;
  onClose: () => void;
}) {
  const remove = useDeleteHousehold();
  const [typed, setTyped] = useState("");
  const errors = fieldErrors(remove.error);
  const matches = typed.trim() === householdName.trim();

  const onSubmit = (event: FormEvent) => {
    event.preventDefault();
    if (!matches) return;
    remove.mutate(typed.trim(), { onSuccess: onClose });
  };

  return (
    <Modal title={t.heading} onClose={onClose}>
      <form noValidate onSubmit={onSubmit} className="flex flex-col gap-4">
        <p className="text-[15px]">{t.body(householdName)}</p>
        <Field label={t.confirmLabel(householdName)} error={errors.confirmName}>
          {(props) => (
            <input
              {...props}
              className={inputClass}
              value={typed}
              autoComplete="off"
              spellCheck={false}
              onChange={(e) => setTyped(e.target.value)}
            />
          )}
        </Field>
        {remove.isError && Object.keys(errors).length === 0 && (
          <FormError message={detailedMessageFor(remove.error)} />
        )}
        <button
          type="submit"
          className={`${dangerButton} w-full`}
          disabled={!matches || remove.isPending}
        >
          {t.confirm}
        </button>
      </form>
    </Modal>
  );
}
