package com.rankedfinance.categories;

import java.util.UUID;

/** A possible matching inflow for an outflow, with the suggestion to confirm or dismiss. */
public record TransferCandidate(UUID suggestionId, TransactionRow in) {}
