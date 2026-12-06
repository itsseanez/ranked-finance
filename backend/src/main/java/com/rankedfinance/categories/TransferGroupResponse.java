package com.rankedfinance.categories;

import java.util.List;

/** One outflow and the inflows that might be its other half, closest date first. */
public record TransferGroupResponse(TransactionRow out, List<TransferCandidate> candidates) {}
