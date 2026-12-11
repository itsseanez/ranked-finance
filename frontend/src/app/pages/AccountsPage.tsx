import { ChevronLeft, Plus } from "lucide-react";
import { useEffect, useRef, type ReactNode } from "react";
import { Link, useSearchParams } from "react-router";
import { AccountList } from "@/features/accounts/AccountList";
import { useAccounts } from "@/features/accounts/api";
import { text } from "@/features/accounts/text";
import { useConnections } from "@/features/connections/api";
import { ConnectionCard } from "@/features/connections/ConnectionCard";
import { ItemLimitCard } from "@/features/connections/ItemLimitCard";
import { text as connectionText } from "@/features/connections/text";
import { useAddAccount, type AddAccountKind } from "@/lib/add-account";

const kinds: AddAccountKind[] = ["cash", "investment", "debt"];

const connectButtonClass =
  "inline-flex h-12 shrink-0 items-center gap-2 rounded-xl bg-accent-fill px-5 text-[15px] font-semibold text-white hover:bg-accent-fill/90 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent";

/**
 * Accounts. It composes two features: connections (a card per bank
 * login, the connection limit) and accounts (the rows, hand-entered cards, and their dialogs). The
 * remaining right-hand sections (appearance, about you, income, notifications) arrive in M7.
 */
export function AccountsPage() {
  const openAddAccount = useAddAccount();
  // Old links (Home's cards used to point here) say ?add=cash|investment|debt. Open the pop-up on
  // that kind once, then drop the param so a refresh doesn't reopen it. The ref keeps React
  // StrictMode's second effect run from opening it twice.
  const [params, setParams] = useSearchParams();
  const requested = params.get("add");
  const handled = useRef(false);
  useEffect(() => {
    if (requested === null) {
      handled.current = false;
      return;
    }
    if (handled.current) return;
    handled.current = true;
    if (kinds.includes(requested as AddAccountKind))
      openAddAccount(requested as AddAccountKind);
    setParams({}, { replace: true });
  }, [requested, openAddAccount, setParams]);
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
            {text.page.title}
          </h1>
          <p className="mt-1 text-[15px] text-ink/70 max-[899px]:hidden">
            {text.page.subtitle}
          </p>
        </div>
        <button
          type="button"
          onClick={() => openAddAccount()}
          aria-label={connectionText.connect.button}
          className={connectButtonClass}
        >
          <Plus className="size-4" aria-hidden />
          <span className="min-[900px]:hidden" aria-hidden>
            {connectionText.connect.phoneButton}
          </span>
          <span className="max-[899px]:hidden" aria-hidden>
            {connectionText.connect.button}
          </span>
        </button>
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
    </div>
  );
}
