package com.rankedfinance.accounts;

import java.time.LocalDate;
import java.util.UUID;

/**
 * An account as the API sends it. Money is a decimal string (ADR 0017), never a JSON number.
 * connectionId and connectionStatus are null for an account that isn't linked; possibleDuplicate is
 * the manual account this one may repeat, or null.
 */
public record AccountResponse(
        UUID id,
        String source,
        String name,
        String institutionName,
        String mask,
        String kind,
        String currency,
        String balance,
        LocalDate balanceAsOf,
        String apr,
        String minimumPayment,
        String updateReminder,
        boolean hidden,
        LocalDate closedOn,
        boolean needsUpdate,
        boolean canDelete,
        UUID connectionId,
        String connectionStatus,
        boolean kindConfirmed,
        AccountMatch possibleDuplicate,
        boolean closedByProvider,
        boolean needsApr) {}
