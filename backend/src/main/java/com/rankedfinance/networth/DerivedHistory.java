package com.rankedfinance.networth;

import com.rankedfinance.common.HouseholdContext;
import com.rankedfinance.common.HouseholdWriteLock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Works a cash or card account's balances back from its transactions for the days before its first
 * real snapshot (the anchor), so history exists before the account was linked. Rows are marked
 * {@code derived}; a real row is never touched. Investments get none: their balance isn't the sum
 * of their transactions.
 *
 * <p>{@link #rebuild} and {@link #rebuildAffected} write rows and expect the caller's transaction
 * to hold {@link HouseholdWriteLock} already (the listener runs inside the publisher's; the
 * backfill takes it itself).
 */
@Component
public class DerivedHistory {

    private static final Logger log = LoggerFactory.getLogger(DerivedHistory.class);

    // The anchor: the oldest real row of the account, with its balance. Filled rows only repeat an
    // earlier balance and derived rows are this class's own output, so neither can be the anchor.
    private static final String ANCHOR =
            """
            select s.date, s.balance, a.kind
            from balance_snapshots s
            join accounts a on a.id = s.account_id
            where s.account_id = :accountId and s.household_id = :householdId
              and a.household_id = :householdId
              and a.kind in ('cash', 'debt') and not s.derived and not s.filled
            order by s.date
            limit 1
            """;

    private static final String EARLIEST =
            """
            select min(date) from transactions
            where account_id = :accountId and household_id = :householdId
              and not pending and parent_transaction_id is null and date <= :anchor
            """;

    private static final String DELETE_DERIVED =
            "delete from balance_snapshots where account_id = :accountId and household_id = :householdId and derived";

    // One pass, no query per day. "daily" sums each day's transactions; the window adds up the days
    // after each one (sorted newest first, "rows between unbounded preceding and 1 preceding" is
    // everything newer than this row), which is the sum over D < date <= anchor. The series uses
    // timestamp arguments so the dates don't depend on the session time zone; "sign" is 1 for cash
    // (balance = anchor - later money in) and -1 for a card (owed grows with spending).
    private static final String WRITE =
            """
            insert into balance_snapshots (account_id, user_id, household_id, date, balance, derived)
            select :accountId, (select user_id from accounts where id = :accountId), :householdId,
                   x.day, x.balance, true
            from (
                select d.day,
                       cast(:balance as numeric(14,2))
                         - :sign * coalesce(sum(d.amount) over (
                             order by d.day desc
                             rows between unbounded preceding and 1 preceding), 0) as balance
                from (
                    select cast(g as date) as day, coalesce(t.amount, 0) as amount
                    from generate_series(
                        cast(:earliest as timestamp), cast(:anchor as timestamp), interval '1 day'
                    ) g
                    left join (
                        select date, sum(amount) as amount from transactions
                        where account_id = :accountId and household_id = :householdId
                          and not pending and parent_transaction_id is null
                          and date between :earliest and :anchor
                        group by date
                    ) t on t.date = cast(g as date)
                ) d
            ) x
            where x.day < :anchor
            on conflict (account_id, date) do nothing
            """;

    private static final String ACCOUNTS_TO_REBUILD =
            """
            select a.id from accounts a
            where a.household_id = :householdId and a.kind in ('cash', 'debt')
              and (select min(s.date) from balance_snapshots s
                   where s.account_id = a.id and not s.derived and not s.filled) >= :fromDate
            """;

    private static final String ACCOUNTS_TO_BACKFILL =
            """
            select a.household_id, a.id from accounts a
            where a.kind in ('cash', 'debt')
              and not exists (select 1 from balance_snapshots s where s.account_id = a.id and s.derived)
              and exists (
                  select 1 from transactions t
                  where t.account_id = a.id and t.household_id = a.household_id
                    and not t.pending and t.parent_transaction_id is null
                    and t.date < (select min(s.date) from balance_snapshots s
                                  where s.account_id = a.id and not s.derived
                                    and not s.filled))
            order by a.household_id
            """;

    private final JdbcClient jdbcClient;
    private final HouseholdWriteLock writeLock;
    private final TransactionTemplate transaction;

    public DerivedHistory(
            JdbcClient jdbcClient,
            HouseholdWriteLock writeLock,
            PlatformTransactionManager transactionManager) {
        this.jdbcClient = jdbcClient;
        this.writeLock = writeLock;
        this.transaction = new TransactionTemplate(transactionManager);
    }

    /**
     * Replaces the account's derived rows with one per day from its earliest transaction through
     * the day before its first real snapshot; returns the rows written. Writes nothing for other
     * kinds, with no real snapshot, or when no transaction is older than the anchor.
     */
    public int rebuild(UUID householdId, UUID accountId) {
        var anchor =
                jdbcClient
                        .sql(ANCHOR)
                        .param("accountId", accountId)
                        .param("householdId", householdId)
                        .query(
                                (rs, i) ->
                                        new Anchor(
                                                rs.getDate("date").toLocalDate(),
                                                rs.getBigDecimal("balance"),
                                                rs.getString("kind")))
                        .optional();
        jdbcClient
                .sql(DELETE_DERIVED)
                .param("accountId", accountId)
                .param("householdId", householdId)
                .update();
        if (anchor.isEmpty()) {
            return 0;
        }
        LocalDate earliest =
                jdbcClient
                        .sql(EARLIEST)
                        .param("accountId", accountId)
                        .param("householdId", householdId)
                        .param("anchor", anchor.get().date())
                        .query(LocalDate.class)
                        .optional()
                        .orElse(null);
        if (earliest == null || !earliest.isBefore(anchor.get().date())) {
            return 0;
        }
        // The series runs through the anchor so its transactions count toward the day before; the
        // anchor's own row is real, so the insert stops the day before.
        return jdbcClient
                .sql(WRITE)
                .param("accountId", accountId)
                .param("householdId", householdId)
                .param("balance", anchor.get().balance())
                .param("sign", "debt".equals(anchor.get().kind()) ? -1 : 1)
                .param("earliest", earliest)
                .param("anchor", anchor.get().date())
                .update();
    }

    /**
     * Rebuilds every cash or card account whose anchor month is the earliest of {@code months} or
     * later: a changed transaction only moves derived days when it is dated before the anchor.
     */
    public void rebuildAffected(UUID householdId, Set<YearMonth> months) {
        if (months.isEmpty()) {
            return;
        }
        LocalDate from = months.stream().min(YearMonth::compareTo).orElseThrow().atDay(1);
        List<UUID> accountIds =
                jdbcClient
                        .sql(ACCOUNTS_TO_REBUILD)
                        .param("householdId", householdId)
                        .param("fromDate", from)
                        .query(UUID.class)
                        .list();
        for (UUID accountId : accountIds) {
            rebuild(householdId, accountId);
        }
    }

    // After StarterData (0), CategoryBackfill (1), the merchant-key backfill (2) and SnapshotFill
    // (3).
    @EventListener(ApplicationReadyEvent.class)
    @Order(4)
    void backfillOnStartup() {
        try {
            backfill();
        } catch (RuntimeException e) {
            // A fixed message: startup continues, and nothing from the failure is echoed.
            log.error("Could not work balance history back from transactions.");
        }
    }

    /**
     * Builds history for accounts that have older transactions but no derived rows yet, across
     * every household (a startup job), each in its own household.
     */
    public void backfill() {
        record Pending(UUID householdId, UUID accountId) {}
        List<Pending> pending =
                jdbcClient
                        .sql(ACCOUNTS_TO_BACKFILL)
                        .query(
                                (rs, i) ->
                                        new Pending(
                                                rs.getObject(1, UUID.class),
                                                rs.getObject(2, UUID.class)))
                        .list();
        for (Pending p : pending) {
            HouseholdContext.run(
                    p.householdId(),
                    () ->
                            transaction.executeWithoutResult(
                                    status -> {
                                        writeLock.lock(p.householdId());
                                        rebuild(p.householdId(), p.accountId());
                                    }));
        }
    }

    private record Anchor(LocalDate date, java.math.BigDecimal balance, String kind) {}
}
