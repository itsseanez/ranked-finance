package com.rankedfinance.sync;

import com.rankedfinance.accounts.AccountKind;
import java.math.BigDecimal;

/**
 * One account as a provider reports it, already normalized: money at 2 decimal places, APR at 3,
 * the balance's sign as the provider gave it (a negative debt is a credit). Fields the provider
 * doesn't supply are null, matching {@code Account}. {@code kindConfirmed} is false when the kind
 * was guessed and the owner should check it.
 */
public record ProviderAccount(
        String providerAccountId,
        String name,
        String rawType,
        String rawSubtype,
        AccountKind kind,
        boolean kindConfirmed,
        String mask,
        String currency,
        BigDecimal currentBalance,
        BigDecimal apr,
        BigDecimal minimumPayment,
        BigDecimal lastStatementBalance,
        BigDecimal lastPaymentAmount,
        BigDecimal lastStatementInterest) {}
