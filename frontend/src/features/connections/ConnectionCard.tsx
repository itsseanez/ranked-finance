import { useState, type ReactNode } from "react";
import { FormError } from "@/components/Field";
import { Menu } from "@/components/Menu";
import { badge, primaryButton, secondaryButton } from "@/components/styles";
import {
  useCreateLinkToken,
  useReconnected,
  type Connection,
  type LinkMode,
} from "@/features/connections/api";
import { DisconnectDialog } from "@/features/connections/DisconnectDialog";
import {
  clearLinkSession,
  saveLinkSession,
} from "@/features/connections/link-session";
import { PlaidLinkOpener } from "@/features/connections/PlaidLinkOpener";
import { text } from "@/features/connections/text";
import { errorMessages, messageFor } from "@/lib/errors";

/** "just now", "5 minutes ago", "yesterday", "3 days ago", in the user's locale. */
function relativeTime(iso: string, now: Date = new Date()): string {
  const seconds = Math.max(
    0,
    Math.round((now.getTime() - new Date(iso).getTime()) / 1000),
  );
  const format = new Intl.RelativeTimeFormat(undefined, { numeric: "auto" });
  if (seconds < 60) return format.format(0, "second");
  if (seconds < 3600) return format.format(-Math.floor(seconds / 60), "minute");
  if (seconds < 86_400)
    return format.format(-Math.floor(seconds / 3600), "hour");
  const days = Math.floor(seconds / 86_400);
  if (days < 30) return format.format(-days, "day");
  if (days < 365) return format.format(-Math.floor(days / 30), "month");
  return format.format(-Math.floor(days / 365), "year");
}

const formatDate = (iso: string) =>
  new Intl.DateTimeFormat(undefined, { dateStyle: "medium" }).format(
    new Date(iso),
  );

type Action = "reconnect" | "add" | "linkAgain" | "disconnect";
type Tone = "good" | "warn" | "bad" | "info";

/** The one thing to show about a connection, most urgent first, and what the owner can do. */
function attention(connection: Connection): {
  label: string;
  tone: Tone;
  actions: Action[];
} {
  if (connection.status === "revoked") {
    return {
      label: text.status.revoked,
      tone: "bad",
      actions: ["linkAgain", "disconnect"],
    };
  }
  if (connection.status === "needs_reconnect") {
    return {
      label: text.status.needsReconnect,
      tone: "warn",
      actions: ["reconnect"],
    };
  }
  if (connection.disconnectAt) {
    return {
      label: text.status.reconnectBefore(formatDate(connection.disconnectAt)),
      tone: "warn",
      actions: ["reconnect"],
    };
  }
  if (connection.newAccountsAvailable) {
    return { label: text.status.newAccounts, tone: "info", actions: ["add"] };
  }
  return { label: text.status.connected, tone: "good", actions: [] };
}

// Tints chosen to keep the badge text at WCAG AA (4.5:1) on its background.
const toneClass: Record<Tone, string> = {
  good: "border-green-200 bg-green-50 text-gain",
  warn: "border-amber-200 bg-amber-50 text-warn",
  bad: "border-red-200 bg-red-50 text-debt",
  info: "border-accent/30 bg-accent-tint text-accent",
};

/** The link mode each update-mode action opens Link in. */
const modeFor: Partial<Record<Action, LinkMode>> = {
  reconnect: "reconnect",
  linkAgain: "reconnect",
  add: "add_accounts",
};

/**
 * One bank connection: its institution, how fresh it is, its status and the action that fixes it,
 * a ··· menu with Disconnect, and its account rows (passed in by the settings page).
 */
export function ConnectionCard({
  connection,
  children,
}: {
  connection: Connection;
  children: ReactNode;
}) {
  const [token, setToken] = useState<string | null>(null);
  const [disconnecting, setDisconnecting] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const linkToken = useCreateLinkToken();
  const reconnected = useReconnected();
  const name = connection.institutionName ?? "";
  const state = attention(connection);
  const busy = linkToken.isPending || reconnected.isPending || token != null;

  const startLink = (mode: LinkMode) => {
    const connectionId = connection.id;
    if (!connectionId || busy) return;
    setError(null);
    linkToken.mutate(
      { connectionId, mode },
      {
        onSuccess: (newToken) => {
          saveLinkSession({ linkToken: newToken, connectionId });
          setToken(newToken);
        },
        onError: (e) => setError(messageFor(e)),
      },
    );
  };

  const finishLink = () => {
    setToken(null);
    clearLinkSession();
  };

  const onLinkSuccess = () => {
    finishLink();
    if (!connection.id) return;
    // The card then shows whatever status the sync left, including still needing a reconnect.
    reconnected.mutate(connection.id, {
      onError: (e) => setError(messageFor(e)),
    });
  };

  const onLinkExit = (failed: boolean) => {
    finishLink();
    if (failed) setError(errorMessages.link_failed);
  };

  const onAction = (action: Action) => {
    const mode = modeFor[action];
    if (mode) startLink(mode);
    else setDisconnecting(true);
  };

  const actionButtons = state.actions.map((action) => (
    <button
      key={action}
      type="button"
      onClick={() => onAction(action)}
      disabled={action !== "disconnect" && busy}
      className={action === "disconnect" ? secondaryButton : primaryButton}
    >
      {text.card[action]}
    </button>
  ));

  return (
    <section
      aria-label={name}
      className="rounded-2xl border border-line bg-card px-5 pt-5 pb-2"
    >
      <div className="flex flex-wrap items-start gap-3">
        <span
          className="grid size-9 shrink-0 place-items-center rounded-lg bg-black/5 text-sm font-semibold"
          aria-hidden
        >
          {name.charAt(0).toUpperCase()}
        </span>
        <div className="min-w-0 flex-1">
          <h2 className="truncate text-base font-semibold">{name}</h2>
          {connection.lastSuccessfulUpdate && (
            <p className="text-[13px] text-ink/70">
              {text.card.updated(relativeTime(connection.lastSuccessfulUpdate))}
            </p>
          )}
        </div>
        <div className="flex items-center gap-2">
          {/* Announced when it changes, so a reconnect's result is heard as well as seen. */}
          <span
            aria-live="polite"
            className={`${badge} ${toneClass[state.tone]}`}
          >
            {state.label}
          </span>
          {/* Desktop: the actions sit beside the badge. Phones: under the accounts (mockup 23). */}
          <div className="flex items-center gap-2 max-[899px]:hidden">
            {actionButtons}
          </div>
          <Menu<"disconnect">
            label={text.card.menu(name)}
            items={[
              { id: "disconnect", label: text.card.disconnect, danger: true },
            ]}
            onSelect={() => setDisconnecting(true)}
          />
        </div>
      </div>
      {connection.status === "revoked" && (
        <p className="pb-3 text-[13px] text-ink/70">
          {text.status.revokedHint}
        </p>
      )}
      {children}
      {actionButtons.length > 0 && (
        <div className="flex flex-wrap gap-2 pb-3 min-[900px]:hidden">
          {actionButtons}
        </div>
      )}
      {error && (
        <div className="pb-3">
          <FormError message={error} />
        </div>
      )}
      {token && (
        <PlaidLinkOpener
          token={token}
          onSuccess={onLinkSuccess}
          onExit={onLinkExit}
        />
      )}
      {disconnecting && (
        <DisconnectDialog
          connection={connection}
          onClose={() => setDisconnecting(false)}
        />
      )}
    </section>
  );
}
