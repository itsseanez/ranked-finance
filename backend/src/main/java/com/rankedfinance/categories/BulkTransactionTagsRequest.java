package com.rankedfinance.categories;

import java.util.List;
import java.util.UUID;

/**
 * Tags to add to and remove from 1 to 500 transactions; at least one of the two lists has a tag.
 */
public record BulkTransactionTagsRequest(
        List<UUID> transactionIds, List<UUID> addTagIds, List<UUID> removeTagIds) {}
