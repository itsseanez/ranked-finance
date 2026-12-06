import { useEffect, useRef } from "react";
import {
  usePlaidLink,
  type PlaidLinkOnSuccessMetadata,
} from "react-plaid-link";

type PlaidLinkOpenerProps = {
  token: string;
  /** Set only on /plaid/oauth, where an OAuth bank returns. */
  receivedRedirectUri?: string;
  onSuccess: (
    publicToken: string,
    metadata: PlaidLinkOnSuccessMetadata,
  ) => void;
  /** Link closed without linking. `failed` is true for an error rather than the user leaving. */
  onExit: (failed: boolean) => void;
};

/**
 * Opens Plaid Link as soon as it's ready, and renders nothing. Mount it with a token to start Link;
 * unmount it to tear Link down.
 */
export function PlaidLinkOpener({
  token,
  receivedRedirectUri,
  onSuccess,
  onExit,
}: PlaidLinkOpenerProps) {
  // Link keeps the callbacks it was created with, so it calls through refs to the latest ones.
  const callbacks = useRef({ onSuccess, onExit });
  useEffect(() => {
    callbacks.current = { onSuccess, onExit };
  }, [onSuccess, onExit]);

  const { open, ready, error } = usePlaidLink({
    token,
    receivedRedirectUri,
    onSuccess: (publicToken, metadata) =>
      publicToken
        ? callbacks.current.onSuccess(publicToken, metadata)
        : callbacks.current.onExit(true),
    onExit: (linkError) => callbacks.current.onExit(linkError != null),
  });

  const opened = useRef(false);
  useEffect(() => {
    if (error) {
      callbacks.current.onExit(true);
    } else if (ready && !opened.current) {
      opened.current = true;
      open();
    }
  }, [ready, error, open]);

  return null;
}
