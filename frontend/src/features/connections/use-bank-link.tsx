import { useCallback, useRef, useState, type ReactNode } from "react";
import type { PlaidLinkOnSuccessMetadata } from "react-plaid-link";
import {
  useCreateLinkToken,
  useExchange,
  type LinkedConnection,
  type LinkVisibility,
} from "@/features/connections/api";
import {
  clearLinkSession,
  saveLinkSession,
  toExchangeRequest,
} from "@/features/connections/link-session";
import { PlaidLinkOpener } from "@/features/connections/PlaidLinkOpener";
import { ReviewLinkedAccountsDialog } from "@/features/connections/ReviewLinkedAccountsDialog";
import { errorMessages, messageFor } from "@/lib/errors";

/**
 * The Plaid flow for a new bank: ask for a link token, open Plaid Link, trade its public token for
 * a connection, then show the review dialog.
 *
 * - `start` does nothing while `busy`.
 * - `busy` is true from the token request until the exchange finishes.
 * - `linkOpen` is true while Plaid Link is open (a token has arrived and Link is mounted), so a
 *   caller can close its own pop-up at that moment.
 * - `element` holds Link and the review dialog; render it exactly once.
 */
export function useBankLink(): {
  /** Starts linking a new bank; its accounts are shared unless `visibility` says private. */
  start: (visibility?: LinkVisibility) => void;
  busy: boolean;
  linkOpen: boolean;
  error: string | null;
  clearError: () => void;
  element: ReactNode;
} {
  const linkToken = useCreateLinkToken();
  const exchange = useExchange();
  const [token, setToken] = useState<string | null>(null);
  const [linked, setLinked] = useState<LinkedConnection | null>(null);
  const [error, setError] = useState<string | null>(null);
  // Held from the token request to the exchange, which must send the same choice.
  const visibilityRef = useRef<LinkVisibility | undefined>(undefined);
  // Set synchronously so two calls in one render can't both pass the busy check.
  const inFlight = useRef(false);
  const busy = linkToken.isPending || exchange.isPending || token != null;

  const clearError = useCallback(() => setError(null), []);

  const start = (visibility?: LinkVisibility) => {
    if (busy || inFlight.current) return; // Link is already on its way.
    inFlight.current = true;
    setError(null);
    visibilityRef.current = visibility;
    linkToken.mutate(
      { visibility },
      {
        onSuccess: (newToken) => {
          saveLinkSession({ linkToken: newToken, visibility });
          setToken(newToken);
        },
        onError: (e) => {
          inFlight.current = false;
          setError(messageFor(e));
        },
      },
    );
  };

  const finishLink = () => {
    setToken(null);
    clearLinkSession();
  };

  const onSuccess = (
    publicToken: string,
    metadata: PlaidLinkOnSuccessMetadata,
  ) => {
    finishLink();
    exchange.mutate(
      toExchangeRequest(publicToken, metadata, visibilityRef.current),
      {
        onSuccess: (result) => {
          inFlight.current = false;
          setLinked(result);
        },
        onError: (e) => {
          inFlight.current = false;
          setError(messageFor(e));
        },
      },
    );
  };

  const onExit = (failed: boolean) => {
    inFlight.current = false;
    finishLink();
    if (failed) setError(errorMessages.link_failed);
  };

  const element = (
    <>
      {token && (
        <PlaidLinkOpener token={token} onSuccess={onSuccess} onExit={onExit} />
      )}
      {linked && (
        <ReviewLinkedAccountsDialog
          linked={linked}
          onClose={() => setLinked(null)}
        />
      )}
    </>
  );

  return {
    start,
    busy,
    linkOpen: token != null,
    error,
    clearError,
    element,
  };
}
