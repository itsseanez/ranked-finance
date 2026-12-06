package com.rankedfinance.networth;

import com.rankedfinance.common.UserWriteLock;
import com.rankedfinance.user.UserRepository;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Writes one closing balance per account per day. A day with no row gets the account's newest
 * earlier balance (gaps between real rows included), so the history has no gaps while the app was
 * down or nothing synced. Its rows are marked {@code filled}, so they never count as the owner
 * updating a balance. It never touches a row that exists, and stops the day before an account
 * closes.
 *
 * <p>Runs at startup and every 15 minutes (like a JS setInterval); each user's fill only writes
 * once that user's local clock has passed 6:00 AM. Scheduling follows SchedulingConfig.
 */
@Component
public class SnapshotFill {

    private static final Logger log = LoggerFactory.getLogger(SnapshotFill.class);

    // For each account, generate_series makes one candidate row per day from its first snapshot
    // through the limit; the lateral subquery picks the newest row on or before that day, and
    // "on conflict do nothing" skips days that already have a row, so only gaps are written.
    // The series uses timestamp (not date) arguments: with dates Postgres picks the timestamptz
    // version and "d::date" would depend on the session time zone.
    // "least(through, closed_on - 1)" keeps closed accounts from getting rows after they close.
    private static final String FILL =
            """
            insert into balance_snapshots (account_id, user_id, date, balance, filled)
            select a.id, a.user_id, cast(d as date), prior.balance, true
            from accounts a
            cross join lateral (
                select min(s.date) as first_date from balance_snapshots s where s.account_id = a.id
            ) first
            cross join lateral generate_series(
                cast(first.first_date as timestamp),
                cast(least(cast(:through as date),
                           coalesce(a.closed_on - 1, cast(:through as date))) as timestamp),
                interval '1 day'
            ) d
            cross join lateral (
                select s.balance from balance_snapshots s
                where s.account_id = a.id and s.date <= cast(d as date)
                order by s.date desc
                limit 1
            ) prior
            where a.user_id = :userId
              and not exists (
                  select 1 from balance_snapshots e where e.account_id = a.id and e.date = cast(d as date)
              )
            on conflict (account_id, date) do nothing
            """;

    private final JdbcClient jdbcClient;
    private final UserRepository users;
    private final UserWriteLock userWriteLock;
    private final TransactionTemplate transaction;
    private final Clock clock;

    public SnapshotFill(
            JdbcClient jdbcClient,
            UserRepository users,
            UserWriteLock userWriteLock,
            PlatformTransactionManager transactionManager,
            Clock clock) {
        this.jdbcClient = jdbcClient;
        this.users = users;
        this.userWriteLock = userWriteLock;
        this.transaction = new TransactionTemplate(transactionManager);
        this.clock = clock;
    }

    // After StarterData (0) and CategoryBackfill (1) and the merchant-key backfill.
    @EventListener(ApplicationReadyEvent.class)
    @Order(3)
    void runOnStartup() {
        run();
    }

    /** One user's failure never stops the others or the scheduler. */
    @Scheduled(cron = "0 */15 * * * *")
    public void run() {
        List<UUID> userIds;
        try {
            userIds = users.allIds();
        } catch (RuntimeException e) {
            log.warn("Could not list users for the daily balance fill");
            return;
        }
        for (UUID userId : userIds) {
            try {
                fillToday(userId);
            } catch (RuntimeException e) {
                // Nothing from the exception is logged: it could carry ids.
                log.warn("Could not fill the daily balances");
            }
        }
    }

    /**
     * Fills every missing day through the last day due now: today once the owner's clock has passed
     * 6:00 AM, otherwise yesterday. "Today" and 6:00 AM are the owner's, not the server's.
     */
    public int fillToday(UUID userId) {
        var zone = users.timeZone(userId);
        return fillThrough(
                userId, SnapshotSchedule.through(clock.instant(), zone, SnapshotSchedule.FILL_AT));
    }

    /** Fills every missing day through {@code through}; returns the number of rows written. */
    public int fillThrough(UUID userId, LocalDate through) {
        Integer written =
                transaction.execute(
                        status -> {
                            userWriteLock.lock(userId);
                            return jdbcClient
                                    .sql(FILL)
                                    .param("userId", userId)
                                    .param("through", through)
                                    .update();
                        });
        return written == null ? 0 : written;
    }
}
