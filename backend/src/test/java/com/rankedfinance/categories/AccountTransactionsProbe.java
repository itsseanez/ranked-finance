package com.rankedfinance.categories;

import java.util.UUID;
import org.springframework.context.ApplicationContext;

/**
 * Lets the full-size check in the demo package time the account transactions read, which is
 * package-private here. It lives in the test sources only.
 */
public final class AccountTransactionsProbe {

    private final AccountTransactionsRepository repository;

    public AccountTransactionsProbe(ApplicationContext context) {
        this.repository = context.getBean(AccountTransactionsRepository.class);
    }

    /** The first page (default size), optionally searched; returns the page. */
    public AccountTransactionPage firstPage(
            UUID householdId, UUID viewerId, UUID accountId, String q) {
        return repository.page(householdId, viewerId, accountId, null, q, null);
    }
}
