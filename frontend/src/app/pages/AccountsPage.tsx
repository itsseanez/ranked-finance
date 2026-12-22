import { Plus } from "lucide-react";
import { useEffect, useRef, type ReactNode } from "react";
import { useSearchParams } from "react-router";
import { AccountList } from "@/features/accounts/AccountList";
import { AccountsByType } from "@/features/accounts/AccountsByType";
import { useAccountsView, withoutAdd } from "@/features/accounts/accounts-view";
import { useAccounts } from "@/features/accounts/api";
import { text } from "@/features/accounts/text";
import { useConnections } from "@/features/connections/api";
import { ConnectionCard } from "@/features/connections/ConnectionCard";
import { ItemLimitCard } from "@/features/connections/ItemLimitCard";
import { text as connectionText } from "@/features/connections/text";
import { useAddAccount, type AddAccountKind } from "@/lib/add-account";
import { PageSubtitle } from "@/components/PageSubtitle";
import { SegmentedControl } from "@/components/SegmentedControl";
import { PageTitle } from "@/components/PageTitle";

const kinds: AddAccountKind[] = ["cash", "investment", "debt"];

const connectButtonClass =
  "inline-flex h-12 shrink-0 items-center gap-2 rounded-xl bg-accent-fill px-5 text-[15px] font-semibold text-white hover:bg-accent-fill/90 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent";

/**
 * Accounts, by type or by bank. By type (the default) is the Cash, Investments, Liabilities, and
 * Property & other cards with their subtotals. By bank composes two features: connections (a card
 * per bank login with Reconnect, the connection limit) and accounts (the rows and their dialogs).
 */
export function AccountsPage() {
  const openAddAccount = useAddAccount();
  const [view, setView] = useAccountsView();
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
    setParams(withoutAdd(params), { replace: true });
  }, [requested, openAddAccount, params, setParams]);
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
      <header className="flex items-start justify-between gap-4">
        <div>
          <PageTitle>{text.page.title}</PageTitle>
          <PageSubtitle className="max-[899px]:hidden">
            {text.page.subtitle}
          </PageSubtitle>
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
      <SegmentedControl
        className="mt-6"
        legend={text.views.label}
        value={view}
        onChange={setView}
        options={[
          { value: "type", label: text.views.byType },
          { value: "bank", label: text.views.byBank },
        ]}
      />
      {view === "type" ? (
        <div className="mt-6">
          <AccountsByType />
        </div>
      ) : (
        // Two columns only when there's a right-hand card; an empty 436px column squeezed the cards.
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
      )}
    </div>
  );
}
