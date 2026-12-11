import { Plus } from "lucide-react";
import { FormError } from "@/components/Field";
import { Menu } from "@/components/Menu";
import { useConnections } from "@/features/connections/api";
import { useBankLink } from "@/features/connections/use-bank-link";
import { text } from "@/features/connections/text";

const buttonClass =
  "inline-flex h-12 shrink-0 items-center gap-2 rounded-xl bg-accent px-5 text-[15px] font-semibold text-white hover:bg-accent/90 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent disabled:opacity-60";

type Choice = "bank" | "manual";

/**
 * "Connect an account". With Plaid configured it offers "Bank (Plaid)" next to "Manual"; without,
 * it goes straight to the manual form. A linked bank opens the review dialog.
 */
export function ConnectBankButton({ onManual }: { onManual: () => void }) {
  const connections = useConnections();
  const { start, error, element } = useBankLink();

  const onSelect = (choice: Choice) =>
    choice === "manual" ? onManual() : start();

  const label = (
    <>
      <Plus className="size-4" aria-hidden />
      <span className="min-[900px]:hidden">{text.connect.phoneButton}</span>
      <span className="max-[899px]:hidden">{text.connect.button}</span>
    </>
  );

  return (
    <div className="flex flex-col items-end gap-2">
      {connections.data?.plaidConfigured ? (
        <Menu<Choice>
          label={text.connect.button}
          items={[
            { id: "bank", label: text.connect.bank },
            { id: "manual", label: text.connect.manual },
          ]}
          onSelect={onSelect}
          buttonClassName={buttonClass}
        >
          {label}
        </Menu>
      ) : (
        <button type="button" onClick={onManual} className={buttonClass}>
          {label}
        </button>
      )}
      <div className="max-w-xs text-right">
        <FormError message={error} />
      </div>
      {element}
    </div>
  );
}
