package com.rankedfinance.categories;

import com.rankedfinance.accounts.AccountDeleted;
import com.rankedfinance.user.MembershipRepository;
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
    private final MembershipRepository memberships;

    public AccountDeletedListener(
            MonthlyTotalsRepository monthlyTotals, MembershipRepository memberships) {
        this.monthlyTotals = monthlyTotals;
        this.memberships = memberships;
    }

    // Like TransactionsChangedListener: held until just before COMMIT, on the delete's connection
    // (and so under its HouseholdWriteLock), so a failure here rolls the delete back too.
    @TransactionalEventListener(phase = TransactionPhase.BEFORE_COMMIT)
    void on(AccountDeleted event) {
        // Temporary until monthly totals move to the household: they are still kept per person,
        // and the deleted account's rows were its owner's, so each member's months are rebuilt
        // (a rebuild that changes nothing is harmless).
        for (MembershipRepository.Member member : memberships.members(event.householdId())) {
            monthlyTotals.recompute(member.userId(), event.months());
        }
    }
}
