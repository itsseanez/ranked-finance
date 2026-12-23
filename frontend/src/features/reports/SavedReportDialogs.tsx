import { FormError } from "@/components/Field";
import { Modal } from "@/components/Modal";
import {
  dangerButton,
  primaryButton,
  secondaryButton,
} from "@/components/styles";
import { text } from "@/features/reports/text";

/** The standard confirm pop-up for deleting the open saved report. */
export function DeleteReportDialog({
  name,
  pending,
  error,
  onConfirm,
  onClose,
}: {
  name: string;
  pending: boolean;
  error: string | null;
  onConfirm: () => void;
  onClose: () => void;
}) {
  const t = text.saved.remove;
  return (
    <Modal
      title={t.title(name)}
      onClose={onClose}
      hints={{ enter: t.enterHint }}
    >
      <p className="text-sm text-ink/70">{t.body}</p>
      <FormError message={error} />
      <div className="mt-6">
        <button
          type="button"
          className={`${dangerButton} w-full`}
          data-autofocus
          disabled={pending}
          onClick={onConfirm}
        >
          {t.confirm}
        </button>
      </div>
    </Modal>
  );
}

/** "Leave without saving?": Save updates the open report first, Leave drops the changes. */
export function LeaveDialog({
  name,
  pending,
  error,
  onSave,
  onLeave,
  onClose,
}: {
  name: string;
  pending: boolean;
  error: string | null;
  onSave: () => void;
  onLeave: () => void;
  onClose: () => void;
}) {
  const t = text.saved.leave;
  return (
    <Modal title={t.title} onClose={onClose}>
      <p className="text-sm text-ink/70">{t.body(name)}</p>
      <FormError message={error} />
      <div className="mt-6 flex flex-col gap-2 sm:flex-row-reverse">
        <button
          type="button"
          className={`${primaryButton} sm:flex-1`}
          data-autofocus
          disabled={pending}
          onClick={onSave}
        >
          {t.save}
        </button>
        <button
          type="button"
          className={`${secondaryButton} sm:flex-1`}
          disabled={pending}
          onClick={onLeave}
        >
          {t.leave}
        </button>
      </div>
    </Modal>
  );
}
