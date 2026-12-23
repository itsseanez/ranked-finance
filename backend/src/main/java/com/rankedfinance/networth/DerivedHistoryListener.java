package com.rankedfinance.networth;

import com.rankedfinance.sync.TransactionsChanged;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Recomputes the history worked back from transactions when a sync (or anything else) changes them,
 * inside the same database transaction, so a failure here rolls the change back too.
 */
@Component
public class DerivedHistoryListener {

    private final DerivedHistory history;

    public DerivedHistoryListener(DerivedHistory history) {
        this.history = history;
    }

    // Like categories.TransactionsChangedListener: held until just before COMMIT, on the
    // publisher's connection (and so under its HouseholdWriteLock).
    @TransactionalEventListener(phase = TransactionPhase.BEFORE_COMMIT)
    void on(TransactionsChanged event) {
        history.rebuildAffected(event.householdId(), event.months());
    }
}
