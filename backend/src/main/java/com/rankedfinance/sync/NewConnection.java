package com.rankedfinance.sync;

/** A finished connect flow. {@code externalId} is the provider's id for it (Plaid's item id). */
public record NewConnection(
        String externalId,
        String institutionId,
        String institutionName,
        ProviderCredential credential) {}
