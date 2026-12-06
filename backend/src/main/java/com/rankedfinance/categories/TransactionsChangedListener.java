package com.rankedfinance.categories;

import com.rankedfinance.sync.TransactionsChanged;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Keeps what depends on transactions up to date when a sync (or anything else) changes them, inside
 * the same database transaction, so a failure here rolls the change back too (ADR 0021).
 */
@Component
public class TransactionsChangedListener {

    private final CategorizationService categorization;
    private final MonthlyTotalsRepository monthlyTotals;

    public TransactionsChangedListener(
            CategorizationService categorization, MonthlyTotalsRepository monthlyTotals) {
        this.categorization = categorization;
        this.monthlyTotals = monthlyTotals;
    }

    // @TransactionalEventListener subscribes to an event, but holds it until the publisher's
    // transaction reaches a phase; BEFORE_COMMIT runs it just before COMMIT, on the same
    // connection. An event published with no transaction open is dropped, so publish inside one.
    @TransactionalEventListener(phase = TransactionPhase.BEFORE_COMMIT)
    void on(TransactionsChanged event) {
        categorization.categorize(event.userId(), event.transactionIds());
        // Next, in this order: transfer suggestions for event.transactionIds() (M3a Task 5), then
        // monthly totals, which read what the steps above decided.
        monthlyTotals.recompute(event.userId(), event.months());
    }
}
