package com.rankedfinance.networth;

import com.rankedfinance.sync.TransactionsChanged;
import com.rankedfinance.user.UserRepository;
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
    private final UserRepository users;

    public DerivedHistoryListener(DerivedHistory history, UserRepository users) {
        this.history = history;
        this.users = users;
    }

    // Like categories.TransactionsChangedListener: held until just before COMMIT, on the
    // publisher's connection (and so under its HouseholdWriteLock).
    @TransactionalEventListener(phase = TransactionPhase.BEFORE_COMMIT)
    void on(TransactionsChanged event) {
        // Temporary until the sync task moves TransactionsChanged to the household: the person's
        // current household, the one their rows are written to (V35's fill trigger).
        users.currentHouseholdId(event.userId())
                .ifPresent(household -> history.rebuildAffected(household, event.months()));
    }
}
