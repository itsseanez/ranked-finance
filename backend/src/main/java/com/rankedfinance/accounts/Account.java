package com.rankedfinance.accounts;

import com.rankedfinance.common.Visibility;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/**
 * An account with its latest snapshot. balance and balanceAsOf are null until one exists.
 * snapshotCount is capped at 2 (0, 1, or "2 or more"); delete read it until Dec 22, 2026, and
 * nothing in the app reads it now. debtType is set on debts only, emergencyFund on cash only,
 * primaryResidence on property only, monthlyContribution on investment kinds only, taxTreatment on
 * retirement accounts only (null means the default; see {@link #effectiveTaxTreatment}).
 * ownerUserId and ownerName are the person who owns it (null on a candidate not yet saved;
 * ownerName is also null when the owner is no longer in the household, a former member), and
 * visibility is "shared" or "private" (see Visibility). addedByUserId and addedByName are the
 * person who added it, by the same rules; unlike the owner, that never changes.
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
        UUID linkedLoanId,
        DebtType debtType,
        boolean paysInFull,
        boolean emergencyFund,
        boolean primaryResidence,
        BigDecimal monthlyContribution,
        BigDecimal lastStatementBalance,
        BigDecimal lastPaymentAmount,
        BigDecimal lastStatementInterest,
        String taxTreatment,
        UUID ownerUserId,
        String ownerName,
        String visibility,
        UUID addedByUserId,
        String addedByName) {

    /** True when only its owner sees it, and it counts in no household total. */
    public boolean isPrivate() {
        return Visibility.PRIVATE.equals(visibility);
    }

    /** What the account is treated as for tax: the stored value or the kind's default. */
    public String effectiveTaxTreatment() {
        return TaxTreatment.effective(kind, taxTreatment);
    }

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
                null,
                null,
                false,
                false,
                false,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                Visibility.SHARED,
                null,
                null);
    }
}
