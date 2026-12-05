package com.rankedfinance.sync;

import com.rankedfinance.accounts.DuplicateAccountMatcher;
import java.util.List;
import java.util.Objects;

/**
 * Catches linking the same bank login twice, before the token exchange creates a second (billed)
 * connection. Pure: no database.
 */
public final class DuplicateItemCheck {
    private DuplicateItemCheck() {}

    /**
     * True when the institution is the same and some incoming account has the same normalized name
     * and the same mask as an existing one. A missing mask never matches.
     */
    public static boolean isDuplicate(
            String institutionId, List<LinkAccount> incoming, List<LinkedAccountRef> existing) {
        if (institutionId == null || incoming == null) {
            return false;
        }
        return existing.stream()
                .filter(e -> institutionId.equals(e.institutionId()))
                .anyMatch(e -> incoming.stream().anyMatch(a -> same(a, e)));
    }

    private static boolean same(LinkAccount a, LinkedAccountRef e) {
        return a != null
                && a.mask() != null
                && Objects.equals(a.mask(), e.mask())
                && DuplicateAccountMatcher.normalize(a.name())
                        .equals(DuplicateAccountMatcher.normalize(e.name()));
    }
}
