package com.rankedfinance.accounts;

import java.util.UUID;

/**
 * The owner's answer to "is this linked account the same as one I entered by hand?". The id of that
 * manual account merges the two; null means "not the same".
 */
public record SameAsRequest(UUID manualAccountId) {}
