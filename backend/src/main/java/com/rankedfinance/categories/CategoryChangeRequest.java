package com.rankedfinance.categories;

import jakarta.validation.constraints.NotBlank;

/**
 * Sets a transaction's category; {@code alwaysForMerchant} (default false) also saves a rule for
 * its merchant.
 */
public record CategoryChangeRequest(@NotBlank String categoryKey, Boolean alwaysForMerchant) {}
