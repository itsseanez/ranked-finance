package com.rankedfinance.accounts;

import com.rankedfinance.common.Visibility;
import java.math.BigDecimal;

/**
 * debtType is required for a debt and must be null for every other kind. visibility is "shared" or
 * "private" (see Visibility); the shorter constructors make a shared account.
 */
public record NewManualAccount(
        String name,
        String institutionName,
        String mask,
        AccountKind kind,
        String currency,
        BigDecimal apr,
        BigDecimal minimumPayment,
        UpdateReminder updateReminder,
        DebtType debtType,
        String visibility) {

    /** A shared account. */
    public NewManualAccount(
            String name,
            String institutionName,
            String mask,
            AccountKind kind,
            String currency,
            BigDecimal apr,
            BigDecimal minimumPayment,
            UpdateReminder updateReminder,
            DebtType debtType) {
        this(
                name,
                institutionName,
                mask,
                kind,
                currency,
                apr,
                minimumPayment,
                updateReminder,
                debtType,
                Visibility.SHARED);
    }

    /** Without a debt type: a debt gets OTHER, which is what the V16 backfill gives an unknown. */
    public NewManualAccount(
            String name,
            String institutionName,
            String mask,
            AccountKind kind,
            String currency,
            BigDecimal apr,
            BigDecimal minimumPayment,
            UpdateReminder updateReminder) {
        this(
                name,
                institutionName,
                mask,
                kind,
                currency,
                apr,
                minimumPayment,
                updateReminder,
                kind == AccountKind.DEBT ? DebtType.OTHER : null);
    }
}
