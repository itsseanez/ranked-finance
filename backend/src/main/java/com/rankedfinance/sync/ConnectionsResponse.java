package com.rankedfinance.sync;

import java.util.List;

/**
 * The connections screen. itemLimit is null when there's no cap; itemsUsed counts every connection
 * ever made, removed ones included, because Plaid's Trial plan limits lifetime connections.
 * connections leaves the removed ones out.
 */
public record ConnectionsResponse(
        boolean plaidConfigured,
        Integer itemLimit,
        int itemsUsed,
        List<ConnectionResponse> connections) {}
