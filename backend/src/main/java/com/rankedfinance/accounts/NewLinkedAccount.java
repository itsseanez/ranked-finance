package com.rankedfinance.accounts;

import java.math.BigDecimal;
import java.util.UUID;

public record NewLinkedAccount(
        UUID connectionId,
        String providerAccountId,
        String name,
        String institutionName,
        String mask,
        String rawType,
        String rawSubtype,
        AccountKind kind,
        boolean kindConfirmed,
        String currency,
        BigDecimal apr,
        BigDecimal minimumPayment,
        BigDecimal lastStatementBalance,
        BigDecimal lastPaymentAmount,
        BigDecimal lastStatementInterest,
        UUID possibleDuplicateOf) {}
