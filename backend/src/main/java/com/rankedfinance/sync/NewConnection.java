package com.rankedfinance.sync;

/**
 * A finished connect flow. {@code externalId} is the provider's id for it (Plaid's item id). {@code
 * institutionLogo} is the bank's logo as PNG bytes, or null when the provider has none.
 */
public record NewConnection(
        String externalId,
        String institutionId,
        String institutionName,
        byte[] institutionLogo,
        ProviderCredential credential) {

    /** A connection whose provider gave no logo. */
    public NewConnection(
            String externalId,
            String institutionId,
            String institutionName,
            ProviderCredential credential) {
        this(externalId, institutionId, institutionName, null, credential);
    }
}
