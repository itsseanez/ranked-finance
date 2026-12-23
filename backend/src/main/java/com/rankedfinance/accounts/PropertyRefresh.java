package com.rankedfinance.accounts;

import com.rankedfinance.common.HouseholdContext;
import com.rankedfinance.households.HouseholdRepository;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Revalues each estimated home that was last valued 30 or more days ago, in its household's time
 * zone. Like PendingCleanup, it only runs when scheduling is on (app.sync.worker-enabled).
 */
@Component
public class PropertyRefresh {

    private static final Logger log = LoggerFactory.getLogger(PropertyRefresh.class);
    static final int REFRESH_DAYS = 30;

    private final AssetService assets;
    private final AccountRepository accounts;
    private final HouseholdRepository households;
    private final Clock clock;

    public PropertyRefresh(
            AssetService assets,
            AccountRepository accounts,
            HouseholdRepository households,
            Clock clock) {
        this.assets = assets;
        this.accounts = accounts;
        this.households = households;
        this.clock = clock;
    }

    /**
     * Hourly, at 30 minutes past, once per household. One home's failure never stops the others.
     */
    @Scheduled(cron = "0 30 * * * *")
    public void run() {
        if (!assets.hasValuer()) {
            return;
        }
        List<UUID> householdIds;
        try {
            householdIds = households.allIds();
        } catch (RuntimeException e) {
            log.warn("Could not list households for the home value refresh");
            return;
        }
        for (UUID householdId : householdIds) {
            HouseholdContext.run(householdId, () -> refreshHousehold(householdId));
        }
    }

    private void refreshHousehold(UUID householdId) {
        List<UUID> due;
        try {
            if (!assets.canLookUp(householdId)) {
                return;
            }
            // "Today" is the household's date, not the server's.
            LocalDate today = LocalDate.now(clock.withZone(households.timeZone(householdId)));
            due = accounts.staleEstimateIds(householdId, today.minusDays(REFRESH_DAYS), today);
        } catch (RuntimeException e) {
            log.warn("Could not find homes due for a new value");
            return;
        }
        for (UUID id : due) {
            try {
                if (!assets.refresh(householdId, id)) {
                    log.warn("No new value was found for a home");
                }
            } catch (RuntimeException e) {
                // Nothing from the exception is logged: it could carry the address.
                log.warn("Could not refresh a home value");
            }
        }
    }
}
