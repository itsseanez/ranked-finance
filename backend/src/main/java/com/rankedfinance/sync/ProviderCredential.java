package com.rankedfinance.sync;

/**
 * The provider's secret for one connection (Plaid's access token), decrypted only while in use.
 * {@code toString()} is redacted so a logged record or exception never prints it.
 */
public record ProviderCredential(String secret) {

    @Override
    public String toString() {
        return "ProviderCredential[redacted]";
    }
}
