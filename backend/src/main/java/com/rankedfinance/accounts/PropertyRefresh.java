package com.rankedfinance.accounts;

import com.rankedfinance.common.HouseholdContext;
import com.rankedfinance.households.HouseholdRepository;
import com.rankedfinance.user.MembershipRepository;
import com.rankedfinance.user.Role;
import com.rankedfinance.user.UserRepository;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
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
    private final HouseholdRepository households;
    private final MembershipRepository memberships;
    private final Clock clock;

    public PropertyRefresh(
            AssetService assets,
            AccountRepository accounts,
            UserRepository users,
            HouseholdRepository households,
            MembershipRepository memberships,
            Clock clock) {
        this.assets = assets;
        this.accounts = accounts;
        this.users = users;
        this.households = households;
        this.memberships = memberships;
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
        UUID userId;
        List<UUID> due;
        try {
            userId = adminOf(householdId).orElse(null);
            // "Today" is the owner's date, not the server's.
            if (userId == null || !assets.canLookUp(userId)) {
                return;
            }
            LocalDate today = LocalDate.now(clock.withZone(users.timeZone(userId)));
            due = accounts.staleEstimateIds(userId, today.minusDays(REFRESH_DAYS), today);
        } catch (RuntimeException e) {
            log.warn("Could not find homes due for a new value");
            return;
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

    /**
     * The household's first admin, whose homes the body above still works on. Temporary: deleted
     * when the refresh moves to the household (its feature task).
     */
    private Optional<UUID> adminOf(UUID householdId) {
        return memberships.members(householdId).stream()
                .filter(m -> m.role() == Role.ADMIN)
                .map(MembershipRepository.Member::userId)
                .findFirst();
    }
}
