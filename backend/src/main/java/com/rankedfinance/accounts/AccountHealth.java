package com.rankedfinance.accounts;

import java.time.LocalDate;
import java.util.List;
import java.util.Set;

/**
 * Counts of accounts that are fine and things that need the owner. Closed accounts count in
 * neither. Pure: pass the data and the date in.
 */
public record AccountHealth(int upToDate, int needsAttention) {

    private static final Set<String> BROKEN = Set.of("needs_reconnect", "revoked");

    /**
     * Each connection that's broken, about to disconnect, or has new accounts adds one. Each open
     * account with a question for the owner (kind to confirm, possible duplicate, missing APR) adds
     * one, hidden or not; a manual account's stale balance adds one only when it's visible. An
     * account counts once however many flags it has.
     */
    public static AccountHealth summarize(
            List<Account> accounts, List<ConnectionFlags> connections, LocalDate today) {
        int ok = 0;
        int attention = 0;
        for (ConnectionFlags connection : connections) {
            if (BROKEN.contains(connection.status())
                    || connection.disconnectSoon()
                    || connection.newAccountsAvailable()) {
                attention++;
            }
        }
        for (Account account : accounts) {
            if (account.closedOn() != null) {
                continue;
            }
            if (hasQuestion(account) || UpdateReminders.needsUpdate(account, today)) {
                attention++;
            } else {
                ok++;
            }
        }
        return new AccountHealth(ok, attention);
    }

    /** An open debt with no interest rate, whatever its source. */
    public static boolean needsApr(Account account) {
        return account.closedOn() == null
                && account.kind() == AccountKind.DEBT
                && account.apr() == null;
    }

    private static boolean hasQuestion(Account account) {
        return !account.kindConfirmed()
                || account.possibleDuplicateOf() != null
                || needsApr(account);
    }
}
