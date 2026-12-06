package com.rankedfinance.sync;

import com.rankedfinance.common.UserWriteLock;
import com.rankedfinance.user.UserRepository;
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
    private final UserRepository users;
    private final UserWriteLock userWriteLock;
    private final TransactionTemplate transaction;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    public PendingCleanup(
            TransactionRepository transactions,
            UserRepository users,
            UserWriteLock userWriteLock,
            PlatformTransactionManager transactionManager,
            ApplicationEventPublisher events,
            Clock clock) {
        this.transactions = transactions;
        this.users = users;
        this.userWriteLock = userWriteLock;
        this.transaction = new TransactionTemplate(transactionManager);
        this.events = events;
        this.clock = clock;
    }

    /** Hourly, at 15 minutes past. One user's failure never stops the others or the scheduler. */
    @Scheduled(cron = "0 15 * * * *")
    public void run() {
        List<UUID> userIds;
        try {
            userIds = users.allIds();
        } catch (RuntimeException e) {
            log.warn("Could not list users for the pending transaction cleanup");
            return;
        }
        for (UUID userId : userIds) {
            try {
                cleanUp(userId);
            } catch (RuntimeException e) {
                // Nothing from the exception is logged: it could carry ids.
                log.warn("Could not drop old pending transactions");
            }
        }
    }

    private void cleanUp(UUID userId) {
        // "Today" is the owner's date, not the server's.
        ZoneId zone = users.timeZone(userId);
        LocalDate cutoff = LocalDate.now(clock.withZone(zone)).minusDays(KEEP_DAYS);
        transaction.executeWithoutResult(
                status -> {
                    userWriteLock.lock(userId);
                    List<LocalDate> dropped = transactions.deletePendingBefore(userId, cutoff);
                    if (dropped.isEmpty()) {
                        return;
                    }
                    Set<YearMonth> months = new HashSet<>();
                    dropped.forEach(d -> months.add(YearMonth.from(d)));
                    // Inside the transaction, so monthly totals are recomputed before the commit.
                    events.publishEvent(new TransactionsChanged(userId, Set.of(), months));
                });
    }
}
