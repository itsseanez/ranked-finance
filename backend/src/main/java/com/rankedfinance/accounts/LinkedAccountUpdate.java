package com.rankedfinance.accounts;

import java.math.BigDecimal;

/** A null field leaves the column as it is; the sync planner decides which fields to send. */
public record LinkedAccountUpdate(
        String mask,
        String rawType,
        String rawSubtype,
        AccountKind kindOrNull,
        Boolean kindConfirmedOrNull,
        BigDecimal aprOrNull,
        BigDecimal minimumPaymentOrNull,
        BigDecimal lastStatementBalanceOrNull,
        BigDecimal lastPaymentAmountOrNull,
        BigDecimal lastStatementInterestOrNull) {}
