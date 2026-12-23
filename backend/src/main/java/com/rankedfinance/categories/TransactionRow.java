package com.rankedfinance.categories;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.LocalDate;
import java.util.UUID;

/**
 * A transaction as the review screens show it. Money is a decimal string (ADR 0017). categoryKey
 * and categorySource are null for a row that was never categorized; merchantLogoId and
 * merchantLogoColor are null when the merchant has no stored image.
 *
 * <p>transferCounterpart is "private" when the row is one half of a transfer whose other half is on
 * a private account the viewer doesn't own (the screen says "Moved to a private account" or "From a
 * private account" by the amount's sign), and null otherwise.
 */
public record TransactionRow(
        UUID id,
        UUID accountId,
        String accountName,
        LocalDate date,
        String amount,
        String currency,
        String description,
        String merchant,
        String merchantKey,
        String categoryKey,
        CategorySource categorySource,
        boolean pending,
        UUID merchantLogoId,
        String merchantLogoColor,
        // @Schema only describes the value in the OpenAPI spec, so the generated type is
        // "private" | null.
        @Schema(
                        allowableValues = {"private"},
                        nullable = true)
                String transferCounterpart) {}
