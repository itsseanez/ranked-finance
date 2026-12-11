package com.rankedfinance.accounts;

import java.util.UUID;

/**
 * The owner's answer to "which property do you live in?". Exactly one of two shapes: an accountId
 * (flag that open property as the primary residence) or ownsNoHome true ("I don't own my home").
 * Anything else is rejected, so a typo'd body can't change the answer.
 */
public record ResidenceRequest(UUID accountId, Boolean ownsNoHome) {}
