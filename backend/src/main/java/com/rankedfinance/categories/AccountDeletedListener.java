package com.rankedfinance.categories;

import com.rankedfinance.accounts.AccountDeleted;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * After an account is deleted permanently, rebuilds the monthly totals of the months its
 * transactions were in, so they equal a full recompute. The other half of a matched transfer keeps
 * its transfer category, so it stays out of spending and income and its month is unchanged.
 */
@Component
public class AccountDeletedListener {

    private final MonthlyTotalsRepository monthlyTotals;

    public AccountDeletedListener(MonthlyTotalsRepository monthlyTotals) {
        this.monthlyTotals = monthlyTotals;
    }

    // Like TransactionsChangedListener: held until just before COMMIT, on the delete's connection
    // (and so under its HouseholdWriteLock), so a failure here rolls the delete back too.
    // First, because the ranks' listener reads these totals.
    @TransactionalEventListener(phase = TransactionPhase.BEFORE_COMMIT)
    @Order(1)
    void on(AccountDeleted event) {
        monthlyTotals.recompute(event.householdId(), event.months());
    }
}
