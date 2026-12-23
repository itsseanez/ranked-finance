package com.rankedfinance.categories;

import com.rankedfinance.common.HouseholdSwitch;
import com.rankedfinance.sync.TransactionsChanged;
import java.util.UUID;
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
    private final HouseholdSwitch householdSwitch;

    public TransactionsChangedListener(
            CategorizationService categorization,
            TransferService transfers,
            MonthlyTotalsRepository monthlyTotals,
            HouseholdSwitch householdSwitch) {
        this.categorization = categorization;
        this.transfers = transfers;
        this.monthlyTotals = monthlyTotals;
        this.householdSwitch = householdSwitch;
    }

    // @TransactionalEventListener subscribes to an event, but holds it until the publisher's
    // transaction reaches a phase; BEFORE_COMMIT runs it just before COMMIT, on the same
    // connection. An event published with no transaction open is dropped, so publish inside one.
    @TransactionalEventListener(phase = TransactionPhase.BEFORE_COMMIT)
    void on(TransactionsChanged event) {
        UUID householdId = event.householdId();
        // In the event's household: a sync also writes the rows of accounts moved to another
        // household (HouseholdSwitch is a no-op when it's the transaction's own).
        householdSwitch.run(
                householdId,
                () -> {
                    categorization.categorize(householdId, event.transactionIds());
                    // Suggestions only propose pairs; nothing is paired until someone confirms,
                    // so the monthly totals below don't depend on them.
                    transfers.suggest(householdId, event.transactionIds());
                    monthlyTotals.recompute(householdId, event.months());
                });
    }
}
