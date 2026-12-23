package com.rankedfinance.networth;

import java.time.LocalDate;
import java.util.UUID;

/**
 * One account on a Home card. balance is as stored (debts positive); inNetWorth is false for the
 * viewer's own private account, an account in the other currency, or one waiting on a
 * possible-duplicate question, and notCountedReason says which ("private", "currency" or
 * "duplicate"; null when counted). equity is null unless the account is a property with a linked
 * loan. institutionName and connectionId (both null for a hand-entered account) let the page show
 * the bank's logo, or its first letter.
 */
public record NetWorthAccount(
        UUID id,
        String name,
        String institutionName,
        UUID connectionId,
        String kind,
        String balance,
        String currency,
        LocalDate balanceAsOf,
        boolean needsUpdate,
        String connectionStatus,
        boolean inNetWorth,
        String notCountedReason,
        String equity) {}
