package com.rankedfinance.categories;

import com.rankedfinance.accounts.AccountMoved;
import com.rankedfinance.accounts.AccountVisibilityChanged;
import com.rankedfinance.common.HouseholdSwitch;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * When an account's history moves into or out of a household's totals (it was made private or
 * shared, or moved to another household), rebuilds the monthly totals of the months its
 * transactions are in, so they equal a full recompute.
 */
@Component
public class AccountHistoryListener {

    private final MonthlyTotalsRepository monthlyTotals;
    private final HouseholdSwitch householdSwitch;

    public AccountHistoryListener(
            MonthlyTotalsRepository monthlyTotals, HouseholdSwitch householdSwitch) {
        this.monthlyTotals = monthlyTotals;
        this.householdSwitch = householdSwitch;
    }

    // Like AccountDeletedListener: held until just before COMMIT, on the change's connection (and
    // so under its HouseholdWriteLock), so a failure here rolls the change back too.
    @TransactionalEventListener(phase = TransactionPhase.BEFORE_COMMIT)
    void on(AccountVisibilityChanged event) {
        monthlyTotals.recompute(event.householdId(), event.months());
    }

    // Both households, each under its own row-level security (HouseholdSwitch); the move holds
    // both households' write locks.
    @TransactionalEventListener(phase = TransactionPhase.BEFORE_COMMIT)
    void on(AccountMoved event) {
        householdSwitch.run(
                event.fromHouseholdId(),
                () -> monthlyTotals.recompute(event.fromHouseholdId(), event.months()));
        householdSwitch.run(
                event.toHouseholdId(),
                () -> monthlyTotals.recompute(event.toHouseholdId(), event.months()));
    }
}
