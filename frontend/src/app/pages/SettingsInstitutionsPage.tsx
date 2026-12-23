import { Link } from "react-router";
import { secondaryButton } from "@/components/styles";
import { FormError } from "@/components/Field";
import { useAddAccount } from "@/lib/add-account";
import { messageFor } from "@/lib/errors";
import { text } from "@/app/pages/text";
import { PageSubtitle } from "@/components/PageSubtitle";
import { PageTitle } from "@/components/PageTitle";
import { useAccounts } from "@/features/accounts/api";
import { useConnections } from "@/features/connections/api";
import { ConnectionCard } from "@/features/connections/ConnectionCard";
import { ItemLimitCard } from "@/features/connections/ItemLimitCard";
import { text as connectionText } from "@/features/connections/text";
import { formatMoney } from "@/lib/money";

/**
 * Settings, Institutions: every bank login (Reconnect, Disconnect, the connection limit) with its
 * open accounts as links to Account detail. The rank warning links to a card here
 * (`connectionHref`), which brings itself into view. This page composes two features, connections
 * and accounts; the features themselves never import each other.
 */
export function SettingsInstitutionsPage() {
  const connections = useConnections();
  const accounts = useAccounts();
  const openAddAccount = useAddAccount();
  const itemLimit = connections.data?.itemLimit;
  // A connection's empty note waits for the accounts, so it never flashes before its rows arrive;
  // if they fail, the cards still show (Reconnect and Disconnect don't need them) with a note.
  const list = accounts.data;
  const loaded = connections.data?.connections ?? [];
  return (
    <section
      id="institutions"
      aria-label={text.institutions.title}
      className="mx-auto max-w-[1160px]"
    >
      <PageTitle>{text.institutions.title}</PageTitle>
      <PageSubtitle>{text.institutions.subtitle}</PageSubtitle>
      <div
        className={`mt-4 grid gap-6 ${
          itemLimit != null
            ? "@min-[61rem]:grid-cols-[minmax(0,1fr)_436px] @min-[61rem]:items-start"
            : "max-w-[720px]"
        }`}
      >
        <div className="flex flex-col gap-4">
          {connections.isPending && (
            <p className="text-sm text-ink/70">{text.institutions.loading}</p>
          )}
          {connections.isError && (
            <FormError message={messageFor(connections.error)} />
          )}
          {connections.isSuccess && loaded.length === 0 && (
            <div className="flex flex-wrap items-center gap-3">
              <p className="text-[15px] text-ink/70">
                {text.institutions.noBanks}
              </p>
              <button
                type="button"
                className={secondaryButton}
                onClick={() => openAddAccount()}
              >
                {connectionText.connect.button}
              </button>
            </div>
          )}
          {loaded.map((connection) => {
            const rows = (list ?? []).filter(
              (a) => a.connectionId === connection.id && a.closedOn == null,
            );
            return (
              <ConnectionCard key={connection.id} connection={connection}>
                {accounts.isError ? (
                  <p className="py-3 text-[15px] text-warn">
                    {text.institutions.accountsFailed}
                  </p>
                ) : !list ? null : rows.length === 0 ? (
                  <p className="py-3 text-[15px] text-ink/70">
                    {connectionText.card.noAccounts}
                  </p>
                ) : (
                  <ul>
                    {rows.map((a) => (
                      <li key={a.id}>
                        <Link
                          to={`/accounts/${a.id}`}
                          className="flex items-center justify-between gap-3 rounded py-3 text-[15px] hover:bg-ink/5 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent"
                        >
                          <span className="min-w-0 break-words">{a.name}</span>
                          <span className="shrink-0 font-semibold tabular-nums">
                            {a.balance
                              ? formatMoney(a.balance, a.currency ?? "USD", {
                                  debt: a.kind === "debt",
                                })
                              : ""}
                          </span>
                        </Link>
                      </li>
                    ))}
                  </ul>
                )}
              </ConnectionCard>
            );
          })}
        </div>
        {itemLimit != null && (
          <ItemLimitCard
            used={connections.data?.itemsUsed ?? 0}
            limit={itemLimit}
          />
        )}
      </div>
    </section>
  );
}
