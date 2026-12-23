package com.rankedfinance.categories;

import com.rankedfinance.common.HouseholdContext;
import com.rankedfinance.common.HouseholdWriteLock;
import com.rankedfinance.user.HouseholdRepository;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Gives a category to rows saved before the pipeline existed (M2b syncs) or while the category list
 * wasn't loaded. Runs at startup, after {@link StarterData}, one household at a time in its own
 * transaction, with {@link HouseholdContext} set to it (a startup job has no request to set it);
 * the service works through each household's rows in batches of 1,000.
 */
@Component
public class CategoryBackfill {

    private static final Logger log = LoggerFactory.getLogger(CategoryBackfill.class);

    private final CategorizationService categorization;
    private final MonthlyTotalsRepository monthlyTotals;
    private final TransferService transfers;
    private final HouseholdWriteLock writeLock;
    private final HouseholdRepository households;
    private final TransactionTemplate transaction;

    public CategoryBackfill(
            CategorizationService categorization,
            MonthlyTotalsRepository monthlyTotals,
            TransferService transfers,
            HouseholdWriteLock writeLock,
            HouseholdRepository households,
            PlatformTransactionManager transactionManager) {
        this.categorization = categorization;
        this.monthlyTotals = monthlyTotals;
        this.transfers = transfers;
        this.writeLock = writeLock;
        this.households = households;
        this.transaction = new TransactionTemplate(transactionManager);
    }

    // StarterData loads the categories at Order(0); this runs after it.
    @EventListener(ApplicationReadyEvent.class)
    @Order(1)
    void runOnStartup() {
        try {
            run();
        } catch (RuntimeException e) {
            // A fixed message: startup continues, and nothing from the failure is echoed.
            log.error("Could not categorize the transactions that had no category.");
        }
    }

    public void run() {
        for (UUID householdId : households.allIds()) {
            HouseholdContext.run(
                    householdId,
                    () ->
                            transaction.executeWithoutResult(
                                    status -> {
                                        writeLock.lock(householdId);
                                        CategorizationService.Changed changed =
                                                categorization.categorizeUncategorized(householdId);
                                        // Rows that had no category were never matched, so match
                                        // them now.
                                        transfers.suggestInChunks(householdId, changed.ids());
                                        monthlyTotals.recompute(householdId, changed.months());
                                    }));
        }
    }
}
