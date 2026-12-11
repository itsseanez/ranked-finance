package com.rankedfinance.accounts;

import java.util.UUID;

/**
 * The owner's answer to "which property do you live in?". The id of an open property flags it as
 * the primary residence; null means "I don't own my home".
 */
public record ResidenceRequest(UUID accountId) {}
