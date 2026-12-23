package com.rankedfinance.categories;

import com.rankedfinance.sync.TransactionsChanged;
import com.rankedfinance.user.UserRepository;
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
    private final TransferService transfers;
    private final MonthlyTotalsRepository monthlyTotals;
    private final UserRepository users;

    public TransactionsChangedListener(
            CategorizationService categorization,
            TransferService transfers,
            MonthlyTotalsRepository monthlyTotals,
            UserRepository users) {
        this.categorization = categorization;
        this.transfers = transfers;
        this.monthlyTotals = monthlyTotals;
        this.users = users;
    }

    // @TransactionalEventListener subscribes to an event, but holds it until the publisher's
    // transaction reaches a phase; BEFORE_COMMIT runs it just before COMMIT, on the same
    // connection. An event published with no transaction open is dropped, so publish inside one.
    @TransactionalEventListener(phase = TransactionPhase.BEFORE_COMMIT)
    void on(TransactionsChanged event) {
        // Temporary until the sync task moves TransactionsChanged to the household: the person's
        // current household, the one their rows are written to (V35's fill trigger).
        users.currentHouseholdId(event.userId())
                .ifPresent(
                        householdId -> {
                            categorization.categorize(householdId, event.transactionIds());
                            // Suggestions only propose pairs; nothing is paired until someone
                            // confirms, so the monthly totals below don't depend on them.
                            transfers.suggest(householdId, event.transactionIds());
                            monthlyTotals.recompute(householdId, event.months());
                        });
    }
}
