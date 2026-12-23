package com.rankedfinance.accounts;

import java.time.LocalDate;

/**
 * Whether an account counts in net worth, and why not. Counted means shared with the household,
 * open on the day, in the home currency, and with no open duplicate question; hidden accounts
 * count. Pure: pass the data in.
 */
public final class NetWorthCounting {

    private NetWorthCounting() {}

    /** Open on {@code today}: not closed, or closing after it. */
    public static boolean open(Account a, LocalDate today) {
        return a.closedOn() == null || today.isBefore(a.closedOn());
    }

    /**
     * Why an open account is left out: "private" (its owner keeps it out of household totals; it
     * comes first because nothing else would make it count), "currency" (not the home currency;
     * answering a duplicate question wouldn't change that, so it comes next), "duplicate" (waiting
     * on "Is this the same as …?"), or null when it counts.
     */
    public static String notCountedReason(Account a, String homeCurrency) {
        if (a.isPrivate()) {
            return "private";
        }
        if (!a.currency().equals(homeCurrency)) {
            return "currency";
        }
        if (a.possibleDuplicateOf() != null) {
            return "duplicate";
        }
        return null;
    }

    public static boolean counted(Account a, String homeCurrency, LocalDate today) {
        return open(a, today) && notCountedReason(a, homeCurrency) == null;
    }
}
