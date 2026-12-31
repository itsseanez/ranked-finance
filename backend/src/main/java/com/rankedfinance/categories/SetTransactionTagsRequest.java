package com.rankedfinance.categories;

import java.util.List;
import java.util.UUID;

/**
 * The transaction's tags from now on (an empty list takes them all off). {@code alwaysForMerchant}
 * (default false) also makes the merchant's rule add all of them.
 */
public record SetTransactionTagsRequest(List<UUID> tagIds, Boolean alwaysForMerchant) {}
