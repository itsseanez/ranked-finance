package com.rankedfinance.ranks;

import com.rankedfinance.accounts.AccountDeleted;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * After a shared account is deleted permanently, works the ranks out again from the day it was
 * added, as if it had never been there: a rank held only through it goes, with no grace period.
 * Closing an account is the choice that keeps the ranks it earned.
 */
@Component
public class AccountDeletedRankListener {

    private final RankDaily daily;

    public AccountDeletedRankListener(RankDaily daily) {
        this.daily = daily;
    }

    // Just before COMMIT, on the delete's connection and under its HouseholdWriteLock, so the
    // account and its ranks go together or not at all. After the monthly totals (order 1), which
    // the ranks read.
    @TransactionalEventListener(phase = TransactionPhase.BEFORE_COMMIT)
    @Order(2)
    void on(AccountDeleted event) {
        event.rankedFrom().ifPresent(from -> daily.redoFrom(event.householdId(), from));
    }
}
