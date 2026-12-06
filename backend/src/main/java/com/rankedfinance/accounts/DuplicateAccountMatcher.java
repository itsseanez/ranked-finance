package com.rankedfinance.accounts;

import java.util.List;
import java.util.Locale;
import java.util.Objects;

/** Finds existing accounts a new one would duplicate. Pure: no database. */
public final class DuplicateAccountMatcher {
    private DuplicateAccountMatcher() {}

    public static List<Account> matches(Account candidate, List<Account> existing) {
        return existing.stream().filter(other -> matches(candidate, other)).toList();
    }

    /** Strips, collapses inner whitespace, and lowercases. Null becomes the empty string. */
    public static String normalize(String value) {
        if (value == null) {
            return "";
        }
        return value.strip().replaceAll("\\s+", " ").toLowerCase(Locale.ROOT);
    }

    private static boolean matches(Account a, Account b) {
        if (a.kind() != b.kind() || a.closedOn() != null || b.closedOn() != null) {
            return false;
        }
        // Accounts in different currencies are never the same: merging them would put one
        // currency's balances on an account kept in another.
        if (!Objects.equals(a.currency(), b.currency())) {
            return false;
        }
        boolean aLinked = a.source() == AccountSource.PROVIDER;
        boolean bLinked = b.source() == AccountSource.PROVIDER;
        if (aLinked && bLinked) {
            // Duplicate Items are caught before the token exchange, not here.
            return false;
        }
        if (aLinked || bLinked) {
            // Institution and kind are enough; masks only have to agree when both exist.
            return sameInstitution(a, b)
                    && (!hasMask(a) || !hasMask(b) || a.mask().equals(b.mask()));
        }
        if (hasInstitution(a) && hasInstitution(b) && hasMask(a) && hasMask(b)) {
            return sameInstitution(a, b) && a.mask().equals(b.mask());
        }
        return a.source() == AccountSource.MANUAL
                && b.source() == AccountSource.MANUAL
                && normalize(a.name()).equals(normalize(b.name()));
    }

    private static boolean hasInstitution(Account account) {
        return !normalize(account.institutionName()).isEmpty();
    }

    private static boolean sameInstitution(Account a, Account b) {
        return hasInstitution(a)
                && normalize(a.institutionName()).equals(normalize(b.institutionName()));
    }

    private static boolean hasMask(Account account) {
        return account.mask() != null && !account.mask().isBlank();
    }
}
