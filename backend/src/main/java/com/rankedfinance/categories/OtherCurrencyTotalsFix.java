package com.rankedfinance.categories;

import com.rankedfinance.common.HouseholdContext;
import com.rankedfinance.user.HouseholdRepository;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/**
 * Monthly totals used to add every account's transactions whatever its currency. They now count the
 * home currency only, so on startup the months of any other-currency account are rebuilt, which
 * corrects totals stored before that rule. It finds nothing to do on an install with one currency,
 * and running it again changes nothing.
 */
@Component
public class OtherCurrencyTotalsFix {

    private static final Logger log = LoggerFactory.getLogger(OtherCurrencyTotalsFix.class);

    private final MonthlyTotalsRepository monthlyTotals;
    private final HouseholdRepository households;

    OtherCurrencyTotalsFix(MonthlyTotalsRepository monthlyTotals, HouseholdRepository households) {
        this.monthlyTotals = monthlyTotals;
        this.households = households;
    }

    // After the category backfill (1) and before the ranks (5), which read these totals.
    @EventListener(ApplicationReadyEvent.class)
    @Order(2)
    void runOnStartup() {
        try {
            run();
        } catch (RuntimeException e) {
            // A fixed message: startup continues, and nothing from the failure is echoed.
            log.error("Could not rebuild the monthly totals of other-currency accounts.");
        }
    }

    public void run() {
        // One household at a time, with HouseholdContext set to it (a startup job has no request
        // to set it); recompute opens one transaction and takes the household's write lock first.
        for (UUID householdId : households.allIds()) {
            HouseholdContext.run(
                    householdId,
                    () ->
                            monthlyTotals.recompute(
                                    householdId, monthlyTotals.otherCurrencyMonths(householdId)));
        }
    }
}
