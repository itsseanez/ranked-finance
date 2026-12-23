package com.rankedfinance.sync;

import com.rankedfinance.common.HouseholdContext;
import com.rankedfinance.common.HouseholdWriteLock;
import com.rankedfinance.user.HouseholdRepository;
import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Drops pending transactions that never posted after 14 days. Like SyncWorker's jobs, it only runs
 * when SchedulingConfig turns scheduling on (app.sync.worker-enabled).
 */
@Component
public class PendingCleanup {

    private static final Logger log = LoggerFactory.getLogger(PendingCleanup.class);
    static final int KEEP_DAYS = 14;

    private final TransactionRepository transactions;
    private final HouseholdRepository households;
    private final HouseholdWriteLock writeLock;
    private final TransactionTemplate transaction;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    public PendingCleanup(
            TransactionRepository transactions,
            HouseholdRepository households,
            HouseholdWriteLock writeLock,
            PlatformTransactionManager transactionManager,
            ApplicationEventPublisher events,
            Clock clock) {
        this.transactions = transactions;
        this.households = households;
        this.writeLock = writeLock;
        this.transaction = new TransactionTemplate(transactionManager);
        this.events = events;
        this.clock = clock;
    }

    /**
     * Hourly, at 15 minutes past, once per household. One household's failure never stops the
     * others or the scheduler.
     */
    @Scheduled(cron = "0 15 * * * *")
    public void run() {
        List<UUID> householdIds;
        try {
            householdIds = households.allIds();
        } catch (RuntimeException e) {
            log.warn("Could not list households for the pending transaction cleanup");
            return;
        }
        for (UUID householdId : householdIds) {
            try {
                HouseholdContext.run(householdId, () -> cleanUp(householdId));
            } catch (RuntimeException e) {
                // Nothing from the exception is logged: it could carry ids.
                log.warn("Could not drop old pending transactions");
            }
        }
    }

    private void cleanUp(UUID householdId) {
        // "Today" is the household's date, not the server's.
        ZoneId zone = households.timeZone(householdId);
        LocalDate cutoff = LocalDate.now(clock.withZone(zone)).minusDays(KEEP_DAYS);
        transaction.executeWithoutResult(
                status -> {
                    writeLock.lock(householdId);
                    List<LocalDate> dropped = transactions.deletePendingBefore(householdId, cutoff);
                    if (dropped.isEmpty()) {
                        return;
                    }
                    Set<YearMonth> months = new HashSet<>();
                    dropped.forEach(d -> months.add(YearMonth.from(d)));
                    // Inside the transaction, so monthly totals are recomputed before the commit.
                    events.publishEvent(new TransactionsChanged(householdId, Set.of(), months));
                });
    }
}
