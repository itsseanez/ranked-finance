package com.rankedfinance.sync;

/**
 * A provider call failed, in provider-neutral terms. Each provider maps its own errors to a {@link
 * Kind}; its exception types never leave its package. The message names only the kind.
 */
public class ProviderException extends RuntimeException {

    public enum Kind {
        /** The user must sign in to the bank again (reconnect). */
        LOGIN_REQUIRED,
        /** The user or bank withdrew access; the connection can't be repaired. */
        REVOKED,
        /** The provider no longer knows this connection. */
        NOT_FOUND,
        /** The provider couldn't be reached or failed on its side; try again later. */
        UNAVAILABLE,
        /** Anything else. */
        FAILED
    }

    private final Kind kind;

    public ProviderException(Kind kind) {
        this(kind, null);
    }

    public ProviderException(Kind kind, Throwable cause) {
        super("Provider call failed: " + kind, cause);
        this.kind = kind;
    }

    public Kind kind() {
        return kind;
    }
}
