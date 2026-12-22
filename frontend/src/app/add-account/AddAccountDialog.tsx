import {
  Banknote,
  Car,
  ChevronRight,
  CreditCard,
  Home,
  Landmark,
  PencilLine,
  PiggyBank,
  Shapes,
  TrendingUp,
} from "lucide-react";
import { useId, type ComponentType } from "react";
import { FormError } from "@/components/Field";
import { Modal } from "@/components/Modal";
import { OptionList } from "@/components/OptionList";
import { text } from "@/app/add-account/text";
import { text as connectionsText } from "@/features/connections/text";
import type {
  AddAccountKind,
  AddAccountPreset,
  AddAssetOptions,
} from "@/lib/add-account";

/** What a row in the type list does: go on to step 2 for an account, or open the asset dialog. */
export type TypeChoice =
  | { account: AddAccountKind; liability?: AddAccountPreset["liability"] }
  | { asset: AddAssetOptions };

type TypeRow = {
  key: keyof typeof text.types;
  icon: ComponentType<{ className?: string; "aria-hidden"?: boolean }>;
  side: "asset" | "debt";
  choice: TypeChoice;
};

const typeRows: TypeRow[] = [
  { key: "cash", icon: PiggyBank, side: "asset", choice: { account: "cash" } },
  {
    key: "investment",
    icon: TrendingUp,
    side: "asset",
    choice: { account: "investment" },
  },
  {
    key: "property",
    icon: Home,
    side: "asset",
    choice: { asset: { tab: "home" } },
  },
  {
    key: "vehicle",
    icon: Car,
    side: "asset",
    choice: { asset: { tab: "other", namePlaceholder: text.carPlaceholder } },
  },
  {
    key: "otherAsset",
    icon: Shapes,
    side: "asset",
    choice: { asset: { tab: "other" } },
  },
  {
    key: "card",
    icon: CreditCard,
    side: "debt",
    choice: { account: "debt", liability: "card" },
  },
  {
    key: "loan",
    icon: Banknote,
    side: "debt",
    choice: { account: "debt", liability: "loan" },
  },
];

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
  const noteId = useId();
  return (
    <div>
      <button
        type="button"
        className={optionClass}
        disabled={disabled}
        aria-describedby={note ? noteId : undefined}
        onClick={onClick}
      >
        <span className="grid size-9 shrink-0 place-items-center rounded-lg bg-accent-tint text-accent">
          <Icon className="size-5" aria-hidden />
        </span>
        <span className="min-w-0 flex-1">
          <span className="block font-semibold">{label}</span>
          <span className="block text-sm text-ink/70">{description}</span>
        </span>
        <ChevronRight className="size-4 shrink-0 text-ink/70" aria-hidden />
      </button>
      {note && (
        <p id={noteId} className="mt-1 px-3 text-sm text-warn">
          {note}
        </p>
      )}
    </div>
  );
}

/** The keys that work in the pop-up. Hidden at phone width, where there are no arrow keys. */
function KeyHints() {
  return (
    <ul
      aria-label={text.keys.label}
      className="mt-5 hidden flex-wrap gap-x-4 gap-y-1 border-t border-line pt-3 text-xs text-ink/70 sm:flex"
    >
      {text.keys.hints.map((hint) => (
        <li key={hint.label}>
          {hint.keys.map((key, i) => (
            <span key={key}>
              {i > 0 && " "}
              <kbd className="rounded border border-line bg-page px-1.5 py-0.5 font-mono text-xs">
                {key}
              </kbd>
            </span>
          ))}{" "}
          {hint.label}
        </li>
      ))}
    </ul>
  );
}

/**
 * Adding an account. Step 1 (only when opened with `chooseType`) lists the types; step 2 offers
 * to link a bank with Plaid or enter it by hand. Both steps live in one modal.
 */
export function AddAccountDialog({
  step,
  chooseType,
  kind,
  liability,
  plaidDisabled,
  manualDisabled,
  limit,
  error,
  onChoose,
  onBack,
  onPlaid,
  onManual,
  onClose,
}: {
  step: "type" | "method";
  /** Which side the type list shows (step 1). */
  chooseType?: "all" | "asset" | "debt";
  kind?: AddAccountKind;
  liability?: AddAccountPreset["liability"];
  plaidDisabled: boolean;
  /** True while a Plaid link is on its way, so the manual form can't be swapped out from under it. */
  manualDisabled: boolean;
  /** Set when every bank connection slot is used. */
  limit: { used: number; limit: number } | null;
  error: string | null;
  onChoose: (choice: TypeChoice) => void;
  /** Set when step 1 was shown, so step 2 can return to it. */
  onBack?: () => void;
  onPlaid: () => void;
  onManual: () => void;
  onClose: () => void;
}) {
  if (step === "type") {
    const side = chooseType ?? "all";
    return (
      <Modal
        title={text.chooseTitle[side]}
        onClose={onClose}
        focusTitleOnChange
        showClose
      >
        <OptionList className="flex flex-col gap-3">
          {typeRows
            .filter((row) => side === "all" || row.side === side)
            .map((row) => (
              <Option
                key={row.key}
                icon={row.icon}
                label={text.types[row.key].label}
                description={text.types[row.key].description}
                onClick={() => onChoose(row.choice)}
              />
            ))}
        </OptionList>
        <KeyHints />
      </Modal>
    );
  }
  return (
    <Modal
      title={text.methodTitle}
      onClose={onClose}
      focusTitleOnChange
      showClose
      back={
        onBack && {
          label: text.back,
          onClick: onBack,
          disabled: manualDisabled,
        }
      }
    >
      <OptionList className="flex flex-col gap-3">
        {kind && (
          <p className="text-sm text-ink/70">{text.title(kind, liability)}</p>
        )}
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
          disabled={manualDisabled}
          onClick={onManual}
        />
        <FormError message={error} />
      </OptionList>
      <KeyHints />
    </Modal>
  );
}
