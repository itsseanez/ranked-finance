package com.rankedfinance.networth;

import com.rankedfinance.accounts.AccountsMerged;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * After a merge, the account's history is worked back again from its first real row, which may now
 * be the manual account's. Rebuilding drops the linked account's derived days after that row, so
 * the fill then closes those gaps at once instead of at its next run.
 */
@Component
public class AccountsMergedListener {

    private final DerivedHistory history;
    private final SnapshotFill fill;

    public AccountsMergedListener(DerivedHistory history, SnapshotFill fill) {
        this.history = history;
        this.fill = fill;
    }

    // Like DerivedHistoryListener: held until just before COMMIT, on the merge's connection (and so
    // under its HouseholdWriteLock), so a failure here rolls the merge back too.
    @TransactionalEventListener(phase = TransactionPhase.BEFORE_COMMIT)
    void on(AccountsMerged event) {
        history.rebuild(event.householdId(), event.accountId());
        fill.fillToday(event.householdId());
    }
}
