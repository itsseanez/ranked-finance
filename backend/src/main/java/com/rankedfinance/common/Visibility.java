package com.rankedfinance.common;

import java.util.Set;

/**
 * Who sees an account (ADR 0030): a {@code shared} account is the whole household's and counts in
 * its totals; a {@code private} one is seen by its owner only, admins included, and counts in no
 * household total. Private visibility is enforced here in the app, not by row-level security,
 * because background jobs (transfer matching, the rank) must read every account of the household.
 *
 * <p>The SQL fragments use the alias {@code a} for {@code accounts} or {@code counted_accounts}.
 */
public final class Visibility {

    public static final String SHARED = "shared";
    public static final String PRIVATE = "private";

    /** What one person sees: the household's shared accounts plus their own private ones. */
    public static final String VISIBLE_TO_VIEWER =
            "(a.visibility = 'shared' or a.owner_user_id = :viewerId)";

    /** What household totals count: shared accounts only, whoever is asking. */
    public static final String SHARED_ONLY = "a.visibility = 'shared'";

    private static final Set<String> VALUES = Set.of(SHARED, PRIVATE);

    private Visibility() {}

    /**
     * {@link #VISIBLE_TO_VIEWER} for an accounts table under another alias, for a query that joins
     * accounts twice (both halves of a transfer).
     */
    public static String visibleToViewer(String alias) {
        return "(%1$s.visibility = 'shared' or %1$s.owner_user_id = :viewerId)".formatted(alias);
    }

    /** True for "shared" or "private". */
    public static boolean isValid(String value) {
        return value != null && VALUES.contains(value);
    }
}
