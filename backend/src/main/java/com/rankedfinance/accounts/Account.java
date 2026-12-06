package com.rankedfinance.accounts;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/**
 * An account with its latest snapshot. balance and balanceAsOf are null until one exists.
 * snapshotCount is capped at 2 (0, 1, or "2 or more"), which is all delete needs to know.
 */
public record Account(
        UUID id,
        AccountSource source,
        String name,
        String institutionName,
        String mask,
        AccountKind kind,
        String currency,
        BigDecimal apr,
        BigDecimal minimumPayment,
        UpdateReminder updateReminder,
        boolean hidden,
        LocalDate closedOn,
        BigDecimal balance,
        LocalDate balanceAsOf,
        int snapshotCount,
        UUID connectionId,
        String connectionStatus,
        String providerAccountId,
        boolean kindConfirmed,
        boolean kindSetByOwner,
        boolean closedByProvider,
        UUID possibleDuplicateOf,
        String possibleDuplicateName,
        String address,
        ValuationSource valuationSource,
        BigDecimal valueLow,
        BigDecimal valueHigh,
        LocalDate valuedOn,
        UUID linkedLoanId) {

    /** The account without any asset fields, which is what every non-property account has. */
    public Account(
            UUID id,
            AccountSource source,
            String name,
            String institutionName,
            String mask,
            AccountKind kind,
            String currency,
            BigDecimal apr,
            BigDecimal minimumPayment,
            UpdateReminder updateReminder,
            boolean hidden,
            LocalDate closedOn,
            BigDecimal balance,
            LocalDate balanceAsOf,
            int snapshotCount,
            UUID connectionId,
            String connectionStatus,
            String providerAccountId,
            boolean kindConfirmed,
            boolean kindSetByOwner,
            boolean closedByProvider,
            UUID possibleDuplicateOf,
            String possibleDuplicateName) {
        this(
                id,
                source,
                name,
                institutionName,
                mask,
                kind,
                currency,
                apr,
                minimumPayment,
                updateReminder,
                hidden,
                closedOn,
                balance,
                balanceAsOf,
                snapshotCount,
                connectionId,
                connectionStatus,
                providerAccountId,
                kindConfirmed,
                kindSetByOwner,
                closedByProvider,
                possibleDuplicateOf,
                possibleDuplicateName,
                null,
                null,
                null,
                null,
                null,
                null);
    }
}
