package com.rankedfinance.accounts;

import java.util.Optional;

/**
 * Looks up what a home is worth from its address. The only implementation is RentCast's; a bean
 * exists only when RENTCAST_API_KEY is set. Like an optional plugin interface in JS.
 */
public interface PropertyValuer {

    /**
     * Empty when the provider has no estimate for the address; throws ApiException when it's down.
     */
    Optional<PropertyEstimate> estimate(String address);
}
