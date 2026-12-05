package com.rankedfinance.sync;

/** How one sync of a connection ended. */
public enum SyncOutcome {
    SYNCED,
    /** The bank needs the user to sign in again; the connection is now {@code needs_reconnect}. */
    LOGIN_REQUIRED,
    /** Access is gone for good; the connection is now {@code revoked}. */
    REVOKED,
    /** The connection doesn't exist or was removed; nothing was done. */
    REMOVED,
    /** The provider couldn't be reached; nothing changed, so try again later. */
    UNAVAILABLE,
    /** Anything else; nothing changed. */
    FAILED
}
