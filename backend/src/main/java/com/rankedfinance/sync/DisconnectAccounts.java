package com.rankedfinance.sync;

import java.util.Locale;
import java.util.Optional;

/**
 * What a disconnect does with the connection's accounts: keep them as hand-entered ({@code KEEP},
 * the default), keep them and close them today ({@code CLOSE}), or delete them permanently ({@code
 * DELETE}, which tombstones each so the provider can't bring it back).
 */
public enum DisconnectAccounts {
    KEEP,
    CLOSE,
    DELETE;

    /** The mode for the API's lowercase value ({@code keep}, {@code close}, {@code delete}). */
    static Optional<DisconnectAccounts> fromParam(String value) {
        for (DisconnectAccounts mode : values()) {
            if (mode.name().toLowerCase(Locale.ROOT).equals(value)) {
                return Optional.of(mode);
            }
        }
        return Optional.empty();
    }
}
