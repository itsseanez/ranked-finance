package com.rankedfinance.networth;

import java.time.LocalDate;
import java.util.UUID;

/**
 * One account on a Home card. balance is as stored (debts positive); inNetWorth is false for an
 * account in the other currency or one waiting on a possible-duplicate question, and
 * notCountedReason says which ("currency" or "duplicate"; null when counted). equity is null unless
 * the account is a property with a linked loan.
 */
public record NetWorthAccount(
        UUID id,
        String name,
        String kind,
        String balance,
        String currency,
        LocalDate balanceAsOf,
        boolean needsUpdate,
        String connectionStatus,
        boolean inNetWorth,
        String notCountedReason,
        String equity) {}
