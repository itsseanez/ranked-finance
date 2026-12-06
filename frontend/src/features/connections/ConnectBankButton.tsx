import { Plus } from "lucide-react";
import { useState } from "react";
import type { PlaidLinkOnSuccessMetadata } from "react-plaid-link";
import { FormError } from "@/components/Field";
import { Menu } from "@/components/Menu";
import {
  useConnections,
  useCreateLinkToken,
  useExchange,
  type LinkedConnection,
} from "@/features/connections/api";
import {
  clearLinkSession,
  saveLinkSession,
  toExchangeRequest,
} from "@/features/connections/link-session";
import { PlaidLinkOpener } from "@/features/connections/PlaidLinkOpener";
import { ReviewLinkedAccountsDialog } from "@/features/connections/ReviewLinkedAccountsDialog";
import { text } from "@/features/connections/text";
import { errorMessages, messageFor } from "@/lib/errors";

const buttonClass =
  "inline-flex h-12 shrink-0 items-center gap-2 rounded-xl bg-accent px-5 text-[15px] font-semibold text-white hover:bg-accent/90 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent disabled:opacity-60";

type Choice = "bank" | "manual";

/**
 * "Connect an account". With Plaid configured it offers "Bank (Plaid)" next to "Manual"; without,
 * it goes straight to the manual form. A linked bank opens the review dialog.
 */
export function ConnectBankButton({ onManual }: { onManual: () => void }) {
  const connections = useConnections();
  const linkToken = useCreateLinkToken();
  const exchange = useExchange();
  const [token, setToken] = useState<string | null>(null);
  const [linked, setLinked] = useState<LinkedConnection | null>(null);
  const [error, setError] = useState<string | null>(null);
  const busy = linkToken.isPending || exchange.isPending || token != null;

  const startBank = () => {
    if (busy) return; // Link is already on its way.
    setError(null);
    linkToken.mutate(
      {},
      {
        onSuccess: (newToken) => {
          saveLinkSession({ linkToken: newToken });
          setToken(newToken);
        },
        onError: (e) => setError(messageFor(e)),
      },
    );
  };

  const onSelect = (choice: Choice) =>
    choice === "manual" ? onManual() : startBank();

  const finishLink = () => {
    setToken(null);
    clearLinkSession();
  };

  const onSuccess = (
    publicToken: string,
    metadata: PlaidLinkOnSuccessMetadata,
  ) => {
    finishLink();
    exchange.mutate(toExchangeRequest(publicToken, metadata), {
      onSuccess: setLinked,
      onError: (e) => setError(messageFor(e)),
    });
  };

  const onExit = (failed: boolean) => {
    finishLink();
    if (failed) setError(errorMessages.link_failed);
  };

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
      {token && (
        <PlaidLinkOpener token={token} onSuccess={onSuccess} onExit={onExit} />
      )}
      {linked && (
        <ReviewLinkedAccountsDialog
          linked={linked}
          onClose={() => setLinked(null)}
        />
      )}
    </div>
  );
}
