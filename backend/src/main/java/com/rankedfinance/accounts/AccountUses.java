package com.rankedfinance.accounts;

import java.util.List;
import java.util.UUID;

/**
 * Something outside this package that relies on one of the household's accounts, such as a plan
 * goal saving into it. An account the household relies on can't be made private or moved to another
 * household until it is unlinked there (409 account_in_use).
 *
 * <p>The plan package implements it: plan already depends on accounts, so accounts asking plan
 * directly would be a package cycle. Spring hands AccountMove every bean that implements this
 * interface (a {@code List<AccountUses>} constructor parameter), so a new feature that holds
 * accounts only adds a bean.
 */
public interface AccountUses {

    /**
     * What in the household holds this account, each as a short phrase that completes "It's ...",
     * such as {@code the goal "Trip"}; empty when nothing does.
     */
    List<String> holding(UUID householdId, UUID accountId);
}
