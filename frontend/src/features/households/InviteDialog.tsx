import { useState, type FormEvent } from "react";
import { Field, FormError } from "@/components/Field";
import { Modal } from "@/components/Modal";
import {
  inputClass,
  primaryButton,
  secondaryButton,
} from "@/components/styles";
import {
  roles,
  useCreateInvite,
  type CreatedInvite,
  type Role,
} from "@/features/households/api";
import { text } from "@/features/households/text";
import { fieldErrors, messageFor } from "@/lib/errors";

const t = text.inviteDialog;

/**
 * Invite someone: pick a role and an optional note, then the link is shown once with a copy
 * button. No email is sent; the admin passes the link on.
 */
export function InviteDialog({ onClose }: { onClose: () => void }) {
  const create = useCreateInvite();
  const [role, setRole] = useState<Role>("member");
  const [name, setName] = useState("");
  const [created, setCreated] = useState<CreatedInvite | null>(null);
  const [copy, setCopy] = useState<"idle" | "copied" | "failed">("idle");
  const errors = fieldErrors(create.error);

  const onSubmit = (event: FormEvent) => {
    event.preventDefault();
    create.mutate(
      { role, name: name.trim() || undefined },
      { onSuccess: setCreated },
    );
  };

  const copyLink = async () => {
    try {
      await navigator.clipboard.writeText(created?.url ?? "");
      setCopy("copied");
    } catch {
      setCopy("failed");
    }
  };

  return (
    <Modal title={t.title} onClose={onClose} focusTitleOnChange>
      {created ? (
        <div className="flex flex-col gap-4">
          <Field label={t.linkLabel} hint={t.onceNote}>
            {(props) => (
              <input
                {...props}
                readOnly
                value={created.url ?? ""}
                onFocus={(e) => e.target.select()}
                className={`${inputClass} font-mono text-[13px]`}
              />
            )}
          </Field>
          <p className="text-[13px] text-ink/70">{t.shownOnce}</p>
          <div className="flex flex-col gap-2">
            <button
              type="button"
              className={`${primaryButton} w-full`}
              data-autofocus
              onClick={() => void copyLink()}
            >
              {t.copy}
            </button>
            <p aria-live="polite" className="text-sm">
              {copy === "copied" && t.copied}
              {copy === "failed" && (
                <span className="text-debt">{t.copyFailed}</span>
              )}
            </p>
            <button
              type="button"
              className={`${secondaryButton} w-full`}
              onClick={onClose}
            >
              {t.done}
            </button>
          </div>
        </div>
      ) : (
        <form noValidate onSubmit={onSubmit} className="flex flex-col gap-4">
          <Field
            label={t.roleLabel}
            hint={text.roleHints[role]}
            error={errors.role}
          >
            {(props) => (
              <select
                {...props}
                className={inputClass}
                value={role}
                onChange={(e) => setRole(e.target.value as Role)}
              >
                {roles.map((r) => (
                  <option key={r} value={r}>
                    {text.roles[r]}
                  </option>
                ))}
              </select>
            )}
          </Field>
          <Field label={t.nameLabel} hint={t.nameHint} error={errors.name}>
            {(props) => (
              <input
                {...props}
                className={inputClass}
                value={name}
                maxLength={100}
                onChange={(e) => setName(e.target.value)}
              />
            )}
          </Field>
          <p className="text-[13px] text-ink/70">{t.onceNote}</p>
          {create.isError && Object.keys(errors).length === 0 && (
            <FormError message={messageFor(create.error)} />
          )}
          <button
            type="submit"
            className={`${primaryButton} w-full`}
            disabled={create.isPending}
          >
            {create.isPending ? t.creating : t.create}
          </button>
        </form>
      )}
    </Modal>
  );
}
