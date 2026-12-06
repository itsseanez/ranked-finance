package com.rankedfinance.networth;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Net worth read from the daily snapshots. Counted means: in counted_accounts (no open duplicate
 * question), in the home currency, and not closed on that day. Every method scopes to the user.
 */
@Repository
public class NetWorthRepository {

    // Debts are negated in SQL so the sum is the net worth. The date filter keeps every
    // "step"-th day counting back from :anchor (step 1 is every day).
    private static final String HISTORY =
            """
            select s.date,
                   sum(case when a.kind = 'debt' then -s.balance else s.balance end) as value,
                   bool_or(s.derived) as derived
            from balance_snapshots s
            join counted_accounts a on a.id = s.account_id
            where s.user_id = :userId
              and a.user_id = :userId
              and a.currency = :currency
              and (a.closed_on is null or s.date < a.closed_on)
              and s.date >= cast(:from as date)
              and s.date <= cast(:anchor as date)
              and mod(cast(:anchor as date) - s.date, :step) = 0
            group by s.date
            order by s.date
            """;

    // "having count(*) > 0" gives no row (not a null sum) when nothing was recorded that day.
    private static final String TOTAL_ON =
            """
            select sum(case when a.kind = 'debt' then -s.balance else s.balance end)
            from balance_snapshots s
            join counted_accounts a on a.id = s.account_id
            where s.user_id = :userId
              and a.user_id = :userId
              and a.currency = :currency
              and (a.closed_on is null or s.date < a.closed_on)
              and s.date = :date
            having count(*) > 0
            """;

    private final JdbcClient jdbcClient;

    public NetWorthRepository(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    /** One day of history: the date, the net worth that day, and whether any of it was derived. */
    public record Day(LocalDate date, BigDecimal value, boolean derived) {}

    /** Days from {@code from} through {@code anchor}, every {@code step} days back from anchor. */
    public List<Day> history(
            UUID userId, String currency, LocalDate from, LocalDate anchor, int step) {
        return jdbcClient
                .sql(HISTORY)
                .param("userId", userId)
                .param("currency", currency)
                .param("from", from)
                .param("anchor", anchor)
                .param("step", step)
                .query(
                        (rs, i) ->
                                new Day(
                                        rs.getDate("date").toLocalDate(),
                                        rs.getBigDecimal("value"),
                                        rs.getBoolean("derived")))
                .list();
    }

    /** The net worth on one day, or empty when no counted account has a row that day. */
    public Optional<BigDecimal> totalOn(UUID userId, String currency, LocalDate date) {
        return jdbcClient
                .sql(TOTAL_ON)
                .param("userId", userId)
                .param("currency", currency)
                .param("date", date)
                .query(BigDecimal.class)
                .optional();
    }
}
