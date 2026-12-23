import { useState } from "react";
import type { PlaidLinkOnSuccessMetadata } from "react-plaid-link";
import { Link, useNavigate } from "react-router";
import { FormError } from "@/components/Field";
import {
  useExchange,
  useReconnected,
  type LinkedConnection,
} from "@/features/connections/api";
import {
  clearLinkSession,
  readLinkSession,
  toExchangeRequest,
} from "@/features/connections/link-session";
import { PlaidLinkOpener } from "@/features/connections/PlaidLinkOpener";
import { ReviewLinkedAccountsDialog } from "@/features/connections/ReviewLinkedAccountsDialog";
import { text } from "@/features/connections/text";
import { errorMessages, messageFor } from "@/lib/errors";

/** Where a new link ends up (Settings, Accounts); a reconnect goes back to Settings, Institutions. */
const NEW_LINK_RETURN_TO = "/settings/accounts";
const RECONNECT_RETURN_TO = "/settings/institutions";

/**
 * Where an OAuth bank sends the browser back (PLAID_REDIRECT_URI). It resumes the Link session
 * saved before Link opened, then finishes the same way as the add-account pop-up.
 */
export function PlaidOAuthPage() {
  const navigate = useNavigate();
  // Read once: the redirect URI must be this page's URL as the bank returned it.
  const [session] = useState(readLinkSession);
  const [redirectUri] = useState(() => window.location.href);
  const [linking, setLinking] = useState(session != null);
  const [linked, setLinked] = useState<LinkedConnection | null>(null);
  const [error, setError] = useState<string | null>(null);
  const exchange = useExchange();
  // The saved session names the connection only when Link was opened to reconnect it.
  const returnTo = session?.connectionId
    ? RECONNECT_RETURN_TO
    : NEW_LINK_RETURN_TO;
  const reconnected = useReconnected();

  const onSuccess = (
    publicToken: string,
    metadata: PlaidLinkOnSuccessMetadata,
  ) => {
    setLinking(false);
    clearLinkSession();
    const onError = (e: unknown) => setError(messageFor(e));
    if (session?.connectionId) {
      reconnected.mutate(session.connectionId, {
        onSuccess: () => navigate(returnTo, { replace: true }),
        onError,
      });
    } else {
      exchange.mutate(
        toExchangeRequest(publicToken, metadata, session?.visibility),
        {
          onSuccess: setLinked,
          onError,
        },
      );
    }
  };

  const onExit = (failed: boolean) => {
    setLinking(false);
    clearLinkSession();
    if (failed) setError(errorMessages.link_failed);
    else navigate(returnTo, { replace: true });
  };

  const message = !session
    ? text.oauth.expired
    : error
      ? null
      : text.oauth.finishing;

  return (
    <div className="mx-auto max-w-[720px]">
      {message && <p className="text-[15px] text-ink/70">{message}</p>}
      <FormError message={error} />
      {(!session || error) && (
        <Link
          to={returnTo}
          className="mt-4 inline-block rounded-lg text-[15px] font-medium text-accent underline hover:text-accent-dark focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent"
        >
          {text.oauth.back}
        </Link>
      )}
      {session && linking && (
        <PlaidLinkOpener
          token={session.linkToken}
          receivedRedirectUri={redirectUri}
          onSuccess={onSuccess}
          onExit={onExit}
        />
      )}
      {linked && (
        <ReviewLinkedAccountsDialog
          linked={linked}
          onClose={() => navigate(returnTo, { replace: true })}
        />
      )}
    </div>
  );
}
