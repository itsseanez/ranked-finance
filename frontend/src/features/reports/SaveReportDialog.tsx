import { useState } from "react";
import { CheckboxField, Field, FormError } from "@/components/Field";
import { Modal } from "@/components/Modal";
import { inputClass, primaryButton } from "@/components/styles";
import type { Period } from "@/features/reports/period";
import {
  nameError,
  opensRelative,
  periodLine,
  requestError,
} from "@/features/reports/saved";
import { text } from "@/features/reports/text";

/**
 * Names a report: Save (and Save as new) also choose whether the period moves with the calendar,
 * Rename only asks for the name. Enter saves; a refused name shows the server's message under it.
 */
export function SaveReportDialog({
  mode,
  initialName = "",
  period,
  today,
  pending,
  error,
  onSave,
  onClose,
}: {
  mode: "save" | "rename";
  initialName?: string;
  /** The page's period, for the "Keep the current period" choice (Save only). */
  period?: Period;
  today?: string;
  pending: boolean;
  error: unknown;
  /** `relative` is true when the report should open to the current period next time. */
  onSave: (name: string, relative: boolean) => void;
  onClose: () => void;
}) {
  const t = text.saved;
  const [name, setName] = useState(initialName);
  // Null until the user ticks it: the default follows `today`, which can arrive after the dialog opens.
  const [picked, setKeep] = useState<boolean | null>(null);
  const keep = picked ?? (!period || !opensRelative(period, today));
  // Custom dates have no unit to follow, so they are always kept.
  const canMove = period?.kind === "period";
  // Until today is known, "the current period" can't be told apart from fixed dates.
  const waiting = pending || (mode === "save" && !today);

  return (
    <Modal
      title={mode === "save" ? t.saveTitle : t.renameTitle}
      onClose={onClose}
      hints={{ enter: mode === "save" ? t.saveHint : t.renameHint }}
    >
      <form
        className="flex flex-col gap-4"
        onSubmit={(event) => {
          event.preventDefault();
          if (!waiting) onSave(name, canMove && !keep);
        }}
      >
        <Field label={t.name} error={nameError(error) ?? undefined}>
          {(props) => (
            <input
              {...props}
              className={inputClass}
              value={name}
              maxLength={60}
              required
              onChange={(e) => setName(e.target.value)}
            />
          )}
        </Field>
        {mode === "save" && period && (
          <CheckboxField
            label={t.keepPeriod}
            checked={keep || !canMove}
            disabled={!canMove}
            onChange={setKeep}
            hints={[periodLine(period, canMove && !keep, today)]}
          />
        )}
        <FormError message={requestError(error)} />
        <button type="submit" className={primaryButton} disabled={waiting}>
          {mode === "save" ? t.save : t.rename}
        </button>
      </form>
    </Modal>
  );
}
