import { Link } from "react-router";
import { Link2 } from "lucide-react";
import { useId, useState } from "react";
import { CheckboxField, FormError } from "@/components/Field";
import { useCanEdit } from "@/lib/can-edit";
import { useLinkBank } from "@/lib/add-account";
import { errorMessages, messageFor } from "@/lib/errors";
import { text } from "@/app/pages/text";
import { PageSubtitle } from "@/components/PageSubtitle";
import { PageTitle } from "@/components/PageTitle";
import { useAccounts } from "@/features/accounts/api";
import { useConnections } from "@/features/connections/api";
import { ConnectionCard } from "@/features/connections/ConnectionCard";
import { ItemLimitCard } from "@/features/connections/ItemLimitCard";
import { text as connectionText } from "@/features/connections/text";
import { formatMoney } from "@/lib/money";

const linkButtonClass =
  "inline-flex h-12 shrink-0 items-center gap-2 rounded-xl bg-accent-fill px-5 text-[15px] font-semibold text-on-accent hover:bg-accent-fill/90 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent disabled:opacity-50 disabled:hover:bg-accent-fill";

/**
 * Settings, Institutions: every bank login (Reconnect, Disconnect, the connection limit) with its
 * open accounts as links to Account detail. The rank warning links to a card here
 * (`connectionHref`), which brings itself into view. This page composes two features, connections
 * and accounts; the features themselves never import each other.
 */
export function SettingsInstitutionsPage() {
  const connections = useConnections();
  const accounts = useAccounts();
  const linkBank = useLinkBank();
  // A guest sees the household's banks but links, reconnects, and disconnects none.
  const canEdit = useCanEdit();
  // "Keep this account private", as in the add pop-up: a bank linked here is shared unless it's on.
  const [keepPrivate, setKeepPrivate] = useState(false);
  const linkNoteId = useId();
  const itemLimit = connections.data?.itemLimit;
  const itemsUsed = connections.data?.itemsUsed;
  const notConfigured = connections.data?.plaidConfigured === false;
  const atLimit =
    itemLimit != null && itemsUsed != null && itemsUsed >= itemLimit;
  const linkNote = notConfigured
    ? errorMessages.provider_not_configured
    : atLimit
      ? errorMessages.connection_limit_reached
      : null;
  const linkDisabled =
    connections.data?.plaidConfigured !== true || atLimit || linkBank.busy;
  // A connection's empty note waits for the accounts, so it never flashes before its rows arrive;
  // if they fail, the cards still show (Reconnect and Disconnect don't need them) with a note.
  const list = accounts.data;
  const loaded = connections.data?.connections ?? [];
  return (
    <section id="institutions" aria-label={text.institutions.title}>
      <header className="flex items-start justify-between gap-4">
        <div>
          <PageTitle>{text.institutions.title}</PageTitle>
          <PageSubtitle>{text.institutions.subtitle}</PageSubtitle>
        </div>
        {canEdit && (
          <button
            type="button"
            onClick={() => linkBank.start(keepPrivate ? "private" : undefined)}
            disabled={linkDisabled}
            aria-describedby={linkNote ? linkNoteId : undefined}
            aria-label={connectionText.link.button}
            className={linkButtonClass}
          >
            <Link2 className="size-4" aria-hidden />
            <span className="min-[900px]:hidden" aria-hidden>
              {connectionText.link.phoneButton}
            </span>
            <span className="max-[899px]:hidden" aria-hidden>
              {connectionText.link.button}
            </span>
          </button>
        )}
      </header>
      {canEdit && (
        <div className="mt-3">
          <CheckboxField
            label={text.institutions.keepPrivate}
            hints={[text.institutions.keepPrivateHint]}
            checked={keepPrivate}
            onChange={setKeepPrivate}
          />
        </div>
      )}
      {canEdit && linkNote && (
        <p id={linkNoteId} className="mt-2 text-[13px] text-ink/70">
          {linkNote}
        </p>
      )}
      {linkBank.error && (
        <div className="mt-2">
          <FormError message={linkBank.error} />
        </div>
      )}
      <div
        className={`mt-4 grid gap-6 ${
          itemLimit != null
            ? "@min-[61rem]:grid-cols-[minmax(0,1fr)_436px] @min-[61rem]:items-start"
            : ""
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
            <p className="text-[15px] text-ink/70">
              {text.institutions.noBanks}
            </p>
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
