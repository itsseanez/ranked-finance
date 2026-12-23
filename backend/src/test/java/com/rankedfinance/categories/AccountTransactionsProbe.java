package com.rankedfinance.categories;

import java.util.UUID;
import org.springframework.context.ApplicationContext;

/**
 * Lets the full-size check in the demo package time the account transactions read, which is
 * package-private here. It lives in the test sources only.
 */
public final class AccountTransactionsProbe {

    private final AccountTransactionsRepository repository;
    private final TransactionSearchRepository search;

    public AccountTransactionsProbe(ApplicationContext context) {
        this.repository = context.getBean(AccountTransactionsRepository.class);
        this.search = context.getBean(TransactionSearchRepository.class);
    }

    /** The first page (default size), optionally searched; returns the page. */
    public AccountTransactionPage firstPage(
            UUID householdId, UUID viewerId, UUID accountId, String q) {
        return repository.page(householdId, viewerId, accountId, null, q, null);
    }

    /** The page holding one transaction (default size), as the command bar opens it. */
    public AccountTransactionPage around(
            UUID householdId, UUID viewerId, UUID accountId, UUID transactionId) {
        return repository.around(householdId, viewerId, accountId, transactionId, null);
    }

    /** The command bar's purchase search (default limit). */
    public TransactionSearchResult search(UUID householdId, UUID viewerId, String q) {
        return search.search(householdId, viewerId, q, null);
    }
}
