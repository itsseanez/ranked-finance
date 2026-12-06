package com.rankedfinance.categories;

import java.util.UUID;

/** An open guess that two transactions are the two halves of one transfer. */
public record TransferSuggestion(UUID id, UUID outTransactionId, UUID inTransactionId) {}
