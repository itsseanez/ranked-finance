import { ChevronRight, Landmark, PencilLine } from "lucide-react";
import type { ComponentType } from "react";
import { FormError } from "@/components/Field";
import { Modal } from "@/components/Modal";
import { text } from "@/app/add-account/text";
import { text as connectionsText } from "@/features/connections/text";
import type { AddAccountKind } from "@/lib/add-account";

const optionClass =
  "flex w-full items-center gap-3 rounded-xl border border-line bg-card p-3 text-left hover:bg-accent-tint focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent disabled:cursor-not-allowed disabled:opacity-60 disabled:hover:bg-card";

function Option({
  icon: Icon,
  label,
  description,
  note,
  disabled,
  onClick,
}: {
  icon: ComponentType<{ className?: string; "aria-hidden"?: boolean }>;
  label: string;
  description: string;
  note?: string;
  disabled?: boolean;
  onClick: () => void;
}) {
  return (
    <button
      type="button"
      className={optionClass}
      disabled={disabled}
      onClick={onClick}
    >
      <span className="grid size-9 shrink-0 place-items-center rounded-lg bg-accent-tint text-accent">
        <Icon className="size-5" aria-hidden />
      </span>
      <span className="min-w-0 flex-1">
        <span className="block font-semibold">{label}</span>
        <span className="block text-sm text-muted">{description}</span>
        {note && <span className="block text-sm text-warn">{note}</span>}
      </span>
      <ChevronRight className="size-4 shrink-0 text-muted" aria-hidden />
    </button>
  );
}

/** The first step of adding an account: link a bank with Plaid, or enter it by hand. */
export function AddAccountDialog({
  kind,
  plaidDisabled,
  limit,
  error,
  onPlaid,
  onManual,
  onClose,
}: {
  kind?: AddAccountKind;
  plaidDisabled: boolean;
  /** Set when every bank connection slot is used. */
  limit: { used: number; limit: number } | null;
  error: string | null;
  onPlaid: () => void;
  onManual: () => void;
  onClose: () => void;
}) {
  return (
    <Modal title={text.title(kind)} onClose={onClose}>
      <div className="flex flex-col gap-3">
        <Option
          icon={Landmark}
          label={text.plaid.label}
          description={text.plaid.description}
          note={
            limit
              ? connectionsText.limit.used(limit.used, limit.limit)
              : undefined
          }
          disabled={plaidDisabled}
          onClick={onPlaid}
        />
        <Option
          icon={PencilLine}
          label={text.manual.label}
          description={text.manual.description}
          onClick={onManual}
        />
        <FormError message={error} />
      </div>
    </Modal>
  );
}
