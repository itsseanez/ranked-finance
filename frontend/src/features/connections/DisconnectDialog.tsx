import { useId, useState, type FormEvent } from "react";
import { FormError } from "@/components/Field";
import { Modal } from "@/components/Modal";
import { dangerButton } from "@/components/styles";
import { useDisconnect, type Connection } from "@/features/connections/api";
import { text } from "@/features/connections/text";
import { messageFor } from "@/lib/errors";

type Choice = "keep" | "close";

/** Disconnects a bank login, keeping its accounts as hand-entered (the default) or closing them. */
export function DisconnectDialog({
  connection,
  onClose,
}: {
  connection: Connection;
  onClose: () => void;
}) {
  const id = useId();
  const [choice, setChoice] = useState<Choice>("keep");
  const [error, setError] = useState<string | null>(null);
  const disconnect = useDisconnect();

  const onSubmit = (event: FormEvent) => {
    event.preventDefault();
    if (!connection.id) return;
    setError(null);
    disconnect.mutate(
      { id: connection.id, accounts: choice },
      { onSuccess: onClose, onError: (e) => setError(messageFor(e)) },
    );
  };

  const options: { value: Choice; label: string; hint: string }[] = [
    {
      value: "keep",
      label: text.disconnect.keep,
      hint: text.disconnect.keepHint,
    },
    {
      value: "close",
      label: text.disconnect.close,
      hint: text.disconnect.closeHint,
    },
  ];

  return (
    <Modal
      title={text.disconnect.title(connection.institutionName ?? "")}
      onClose={onClose}
      hints={{ enter: text.disconnect.enterHint }}
      // Enter on the first radio submits the form, so focus starts on the X.
      initialFocus="close"
    >
      <form noValidate onSubmit={onSubmit} className="flex flex-col gap-4">
        <p className="text-sm text-ink/70">{text.disconnect.body}</p>
        <fieldset className="flex flex-col gap-2">
          <legend className="sr-only">{text.disconnect.choices}</legend>
          {options.map((option) => (
            <div
              key={option.value}
              className="flex items-start gap-3 rounded-xl border border-line p-3 has-checked:border-accent has-checked:bg-accent-tint"
            >
              <input
                id={`${id}-${option.value}`}
                type="radio"
                name={`${id}-accounts`}
                value={option.value}
                checked={choice === option.value}
                onChange={() => setChoice(option.value)}
                aria-describedby={`${id}-${option.value}-hint`}
                className="mt-1 size-4 accent-accent focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent"
              />
              <div className="flex flex-col">
                <label
                  htmlFor={`${id}-${option.value}`}
                  className="cursor-pointer text-[15px] font-medium"
                >
                  {option.label}
                </label>
                <p
                  id={`${id}-${option.value}-hint`}
                  className="text-[13px] text-ink/70"
                >
                  {option.hint}
                </p>
              </div>
            </div>
          ))}
        </fieldset>
        <FormError message={error} />
        <div className="mt-2 flex justify-end gap-3">
          <button
            type="submit"
            className={dangerButton}
            disabled={disconnect.isPending}
          >
            {text.disconnect.confirm}
          </button>
        </div>
      </form>
    </Modal>
  );
}
