import { useState, type FormEvent } from "react";
import { Field, FormError } from "@/components/Field";
import { Modal } from "@/components/Modal";
import { inputClass, primaryButton } from "@/components/styles";
import { useCreateHousehold } from "@/features/households/api";
import { text } from "@/features/households/text";
import { fieldErrors, messageFor } from "@/lib/errors";
import { useMe } from "@/lib/me";

const currencies = ["USD", "CAD"] as const;

/**
 * Creates a household with you as its admin, then switches to it (it starts empty). The time zone
 * comes from this browser; the home currency is chosen here, once.
 */
export function NewHouseholdDialog({ onClose }: { onClose: () => void }) {
  const me = useMe();
  const create = useCreateHousehold();
  const timeZone = Intl.DateTimeFormat().resolvedOptions().timeZone;
  const [name, setName] = useState(() =>
    me.data?.displayName
      ? text.newHousehold.defaultName(me.data.displayName)
      : "",
  );
  const [currency, setCurrency] = useState<(typeof currencies)[number]>("USD");
  const t = text.newHousehold;
  const errors = fieldErrors(create.error);

  const onSubmit = (event: FormEvent) => {
    event.preventDefault();
    create.mutate(
      { name: name.trim(), homeCurrency: currency, timeZone },
      { onSuccess: onClose },
    );
  };

  return (
    <Modal title={t.title} onClose={onClose}>
      <form noValidate onSubmit={onSubmit} className="flex flex-col gap-4">
        <Field label={t.nameLabel} error={errors.name}>
          {(props) => (
            <input
              {...props}
              className={inputClass}
              value={name}
              maxLength={100}
              required
              onChange={(e) => setName(e.target.value)}
            />
          )}
        </Field>
        <Field
          label={t.currencyLabel}
          hint={t.currencyHint}
          error={errors.homeCurrency}
        >
          {(props) => (
            <select
              {...props}
              className={inputClass}
              value={currency}
              onChange={(e) =>
                setCurrency(e.target.value as (typeof currencies)[number])
              }
            >
              {currencies.map((code) => (
                <option key={code} value={code}>
                  {t.currencies[code]}
                </option>
              ))}
            </select>
          )}
        </Field>
        <p className="text-[13px] text-ink/70">{t.timeZoneHint(timeZone)}</p>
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
    </Modal>
  );
}
