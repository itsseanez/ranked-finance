import type { PlaidLinkOnSuccessMetadata } from "react-plaid-link";
import type {
  ExchangeRequest,
  LinkVisibility,
} from "@/features/connections/api";

/**
 * The Link session in progress. An OAuth bank sends the browser away and back to /plaid/oauth,
 * which reads this to resume the same Link token, and to know whether it was a new bank (no
 * connection id) or update mode on an existing connection.
 */
export type LinkSession = {
  linkToken: string;
  connectionId?: string;
  /** A new bank's chosen visibility, so an OAuth return still links it the way it was asked. */
  visibility?: LinkVisibility;
};

const SESSION_KEY = "rankedfinance.plaidLink";

/** Storage can be missing or throw (private windows, blocked site data); Link still works without OAuth. */
export function saveLinkSession(session: LinkSession) {
  try {
    sessionStorage.setItem(SESSION_KEY, JSON.stringify(session));
  } catch {
    // Without storage only an OAuth bank can't resume; every other bank finishes in place.
  }
}

export function readLinkSession(): LinkSession | null {
  try {
    const raw = sessionStorage.getItem(SESSION_KEY);
    const parsed: unknown = raw ? JSON.parse(raw) : null;
    if (
      parsed &&
      typeof parsed === "object" &&
      "linkToken" in parsed &&
      typeof parsed.linkToken === "string"
    ) {
      return parsed as LinkSession;
    }
  } catch {
    // Unreadable or malformed: treat as no session.
  }
  return null;
}

export function clearLinkSession() {
  try {
    sessionStorage.removeItem(SESSION_KEY);
  } catch {
    // Nothing to clear.
  }
}

/** What Link's onSuccess hands over, shaped for POST /connections. */
export function toExchangeRequest(
  publicToken: string,
  metadata: PlaidLinkOnSuccessMetadata,
  visibility?: LinkVisibility,
): ExchangeRequest {
  return {
    ...(visibility && { visibility }),
    publicToken,
    institutionId: metadata.institution?.institution_id ?? "",
    accounts: metadata.accounts.map(({ name, mask }) => ({
      name,
      mask: mask ?? undefined,
    })),
  };
}
