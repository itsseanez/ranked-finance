package com.rankedfinance.accounts;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/** A new home, car, or other asset. The valuation fields are null for an other_asset. */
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
        UUID linkedLoanId) {}
