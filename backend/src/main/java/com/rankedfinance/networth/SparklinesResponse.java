package com.rankedfinance.networth;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * The accounts panel's 30-day lines: one per listed account (its own balance, own currency) and one
 * per group with a counted account (raw balances, debts positive). Points are two-decimal strings,
 * one per day from {@code from} through {@code to}; a series can start later when an account is
 * new. The percent is a one-decimal string, or null when there's no base to measure from.
 */
public record SparklinesResponse(
        LocalDate from,
        LocalDate to,
        List<AccountSparkline> accounts,
        List<GroupSparkline> groups) {

    // A record nested in another is just a namespaced record; OpenAPI names it by its simple name.
    public record AccountSparkline(UUID accountId, List<String> points, String percent) {}

    public record GroupSparkline(String key, List<String> points, String percent) {}
}
