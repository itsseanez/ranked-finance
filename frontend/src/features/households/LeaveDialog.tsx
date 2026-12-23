import { useState, type FormEvent } from "react";
import { Field, FormError } from "@/components/Field";
import { Modal } from "@/components/Modal";
import { dangerButton, inputClass } from "@/components/styles";
import {
  useLeaveHousehold,
  useOwnsPrivateAccounts,
} from "@/features/households/api";
import { text } from "@/features/households/text";
import { detailedMessageFor } from "@/lib/errors";
import { useMe } from "@/lib/me";

const t = text.leave;

/**
 * Leave the current household. Shared accounts you own stay with it; your private accounts here
 * move to a new household of your own (the server makes one only when you have any), or to another
 * household where you're a member or admin.
 */
export function LeaveDialog({
  householdName,
  onClose,
}: {
  householdName: string;
  onClose: () => void;
}) {
  const me = useMe();
  const leave = useLeaveHousehold();
  const [moveTo, setMoveTo] = useState("");
  const currentId = me.data?.household?.id;
  // Only someone who owns private accounts here has anything to move (a guest made so before
  // Dec 23, 2026 may still).
  const ownsPrivate = useOwnsPrivateAccounts().data === true;
  const targets = (me.data?.households ?? []).filter(
    (h) => h.id !== currentId && h.role !== "guest",
  );

  const onSubmit = (event: FormEvent) => {
    event.preventDefault();
    leave.mutate(moveTo || null, { onSuccess: onClose });
  };

  return (
    <Modal title={t.title(householdName)} onClose={onClose}>
      <form noValidate onSubmit={onSubmit} className="flex flex-col gap-4">
        <p className="text-[15px]">{t.body}</p>
        {ownsPrivate && (
          <>
            {targets.length === 0 && (
              <p className="text-[15px]">{t.privateNote}</p>
            )}
            {targets.length > 0 && (
              <Field label={t.moveLabel}>
                {(props) => (
                  <select
                    {...props}
                    className={inputClass}
                    value={moveTo}
                    onChange={(e) => setMoveTo(e.target.value)}
                  >
                    <option value="">{t.newHousehold}</option>
                    {targets.map((h) => (
                      <option key={h.id} value={h.id}>
                        {t.moveTo(h.name ?? "")}
                      </option>
                    ))}
                  </select>
                )}
              </Field>
            )}
          </>
        )}
        {leave.isError && (
          <FormError message={detailedMessageFor(leave.error)} />
        )}
        <button
          type="submit"
          className={`${dangerButton} w-full`}
          disabled={leave.isPending}
        >
          {t.confirm}
        </button>
      </form>
    </Modal>
  );
}
