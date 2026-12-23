package com.rankedfinance.accounts;

import com.rankedfinance.common.Visibility;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/**
 * A new home, car, or other asset. The valuation fields are null for an other_asset. visibility is
 * "shared" or "private" (see Visibility); the shorter constructor makes a shared asset.
 */
public record NewAsset(
        String name,
        AccountKind kind,
        String currency,
        UpdateReminder updateReminder,
        String address,
        ValuationSource valuationSource,
        BigDecimal valueLow,
        BigDecimal valueHigh,
        LocalDate valuedOn,
        UUID linkedLoanId,
        String visibility) {

    /** A shared asset. */
    public NewAsset(
            String name,
            AccountKind kind,
            String currency,
            UpdateReminder updateReminder,
            String address,
            ValuationSource valuationSource,
            BigDecimal valueLow,
            BigDecimal valueHigh,
            LocalDate valuedOn,
            UUID linkedLoanId) {
        this(
                name,
                kind,
                currency,
                updateReminder,
                address,
                valuationSource,
                valueLow,
                valueHigh,
                valuedOn,
                linkedLoanId,
                Visibility.SHARED);
    }
}
