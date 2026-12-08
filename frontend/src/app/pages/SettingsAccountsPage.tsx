import { ChevronLeft } from "lucide-react";
import { useState, type ReactNode } from "react";
import { Link, useSearchParams } from "react-router";
import { AccountList } from "@/features/accounts/AccountList";
import { AddManualAccountDialog } from "@/features/accounts/AddManualAccountDialog";
import { useAccounts } from "@/features/accounts/api";
import { text } from "@/features/accounts/text";
import { useConnections } from "@/features/connections/api";
import { ConnectBankButton } from "@/features/connections/ConnectBankButton";
import { ConnectionCard } from "@/features/connections/ConnectionCard";
import { ItemLimitCard } from "@/features/connections/ItemLimitCard";
import { text as connectionText } from "@/features/connections/text";

/**
 * Settings & accounts. It composes two features: connections (the Connect button, a card per bank
 * login, the connection limit) and accounts (the rows, hand-entered cards, and their dialogs). The
 * remaining right-hand sections (appearance, about you, income, notifications) arrive in M7.
 */
export function SettingsAccountsPage() {
  const [adding, setAdding] = useState(false);
  // Home's cards link here with ?add=cash|investment|debt, which opens the form on that kind.
  const [params, setParams] = useSearchParams();
  const requested = params.get("add");
  const addKind =
    requested === "cash" || requested === "investment" || requested === "debt"
      ? requested
      : null;
  const closeAdd = () => {
    setAdding(false);
    if (requested) setParams({}, { replace: true });
  };
  const connections = useConnections();
  const byId = new Map(
    (connections.data?.connections ?? []).map((c) => [c.id, c]),
  );
  const itemLimit = connections.data?.itemLimit;
  // A connection with no accounts on the list (all skipped, say) still needs its own card, or it
  // couldn't be reconnected or disconnected. Wait for the accounts, so no card shows twice.
  const accounts = useAccounts();
  const withAccounts = new Set(accounts.data?.map((a) => a.connectionId));
  const emptyConnections = accounts.data
    ? (connections.data?.connections ?? []).filter(
        (c) => !withAccounts.has(c.id),
      )
    : [];

  const connectionCard = (connectionId: string, rows: ReactNode) => {
    const connection = byId.get(connectionId);
    return connection ? (
      <ConnectionCard connection={connection}>{rows}</ConnectionCard>
    ) : null;
  };

  return (
    <div className="mx-auto max-w-[1160px]">
      {/* A way back home above the title at every width, the same link as on Account detail. */}
      <Link
        to="/"
        className="mb-4 inline-flex items-center gap-2 rounded-lg text-[17px] focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent min-[900px]:mb-6 min-[900px]:text-[15px] min-[900px]:font-medium"
      >
        <ChevronLeft className="size-5 min-[900px]:size-4" aria-hidden />
        {text.page.back}
      </Link>
      <header className="flex items-start justify-between gap-4">
        <div>
          <h1 className="text-[28px] leading-tight font-bold min-[900px]:font-semibold">
            <span className="min-[900px]:hidden">{text.page.phoneTitle}</span>
            <span className="max-[899px]:hidden">{text.page.title}</span>
          </h1>
          <p className="mt-1 text-[15px] text-ink/70 max-[899px]:hidden">
            {text.page.subtitle}
          </p>
        </div>
        <ConnectBankButton onManual={() => setAdding(true)} />
      </header>
      {/* Two columns only when there's a right-hand card; an empty 436px column squeezed the cards. */}
      <div
        className={`mt-6 grid gap-6 ${
          itemLimit != null
            ? "min-[1200px]:grid-cols-[minmax(0,1fr)_436px] min-[1200px]:items-start"
            : "max-w-[720px]"
        }`}
      >
        <div className="flex flex-col gap-4">
          {emptyConnections.map((connection) => (
            <ConnectionCard key={connection.id} connection={connection}>
              <p className="py-3 text-[15px] text-ink/70">
                {connectionText.card.noAccounts}
              </p>
            </ConnectionCard>
          ))}
          <AccountList connectionCard={connectionCard} />
        </div>
        {itemLimit != null && (
          <ItemLimitCard
            used={connections.data?.itemsUsed ?? 0}
            limit={itemLimit}
          />
        )}
      </div>
      {(adding || addKind) && (
        <AddManualAccountDialog
          onClose={closeAdd}
          initialKind={addKind ?? undefined}
        />
      )}
    </div>
  );
}
