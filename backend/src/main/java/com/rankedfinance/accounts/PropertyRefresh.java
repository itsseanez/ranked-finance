package com.rankedfinance.accounts;

import com.rankedfinance.user.UserRepository;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Revalues each estimated home that was last valued 30 or more days ago, in the owner's time zone.
 * Like PendingCleanup, it only runs when scheduling is on (app.sync.worker-enabled).
 */
@Component
public class PropertyRefresh {

    private static final Logger log = LoggerFactory.getLogger(PropertyRefresh.class);
    static final int REFRESH_DAYS = 30;

    private final AssetService assets;
    private final AccountRepository accounts;
    private final UserRepository users;
    private final Clock clock;

    public PropertyRefresh(
            AssetService assets, AccountRepository accounts, UserRepository users, Clock clock) {
        this.assets = assets;
        this.accounts = accounts;
        this.users = users;
        this.clock = clock;
    }

    /** Hourly, at 30 minutes past. One home's failure never stops the others. */
    @Scheduled(cron = "0 30 * * * *")
    public void run() {
        if (!assets.hasValuer()) {
            return;
        }
        List<UUID> userIds;
        try {
            userIds = users.allIds();
        } catch (RuntimeException e) {
            log.warn("Could not list users for the home value refresh");
            return;
        }
        for (UUID userId : userIds) {
            List<UUID> due;
            try {
                // "Today" is the owner's date, not the server's.
                if (!assets.canLookUp(userId)) {
                    continue;
                }
                LocalDate today = LocalDate.now(clock.withZone(users.timeZone(userId)));
                due = accounts.staleEstimateIds(userId, today.minusDays(REFRESH_DAYS), today);
            } catch (RuntimeException e) {
                log.warn("Could not find homes due for a new value");
                continue;
            }
            for (UUID id : due) {
                try {
                    if (!assets.refresh(userId, id)) {
                        log.warn("No new value was found for a home");
                    }
                } catch (RuntimeException e) {
                    // Nothing from the exception is logged: it could carry the address.
                    log.warn("Could not refresh a home value");
                }
            }
        }
    }
}
