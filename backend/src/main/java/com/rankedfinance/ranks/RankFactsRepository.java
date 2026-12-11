package com.rankedfinance.ranks;

import java.math.BigDecimal;
import java.sql.Date;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Spending, income, and investing facts for the rank rules. Every method scopes to the user and
 * reads counted accounts only: no open duplicate question (the {@code counted_accounts} view), the
 * install's home currency, and not dated after the account closed. Pending rows and split parents
 * are left out, as in {@code monthly_totals}.
 */
@Repository
public class RankFactsRepository {

    // Shared by the transaction queries. A split parent is skipped because its lines count instead.
    private static final String COUNTED_ROWS =
            """
            from transactions t
            join counted_accounts a on a.id = t.account_id and a.user_id = t.user_id
            join users u on u.id = t.user_id
            where t.user_id = :userId
              and a.currency = u.home_currency
              and not (a.closed_on is not null and t.date > a.closed_on)
              and t.pending = false
              and not exists (select 1 from transactions c where c.parent_transaction_id = t.id)
            """;

    private final JdbcClient jdbcClient;

    public RankFactsRepository(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    /** The date of the oldest posted transaction on a counted account. */
    public Optional<LocalDate> earliestTransaction(UUID userId) {
        return jdbcClient
                .sql("select min(t.date) " + COUNTED_ROWS)
                .param("userId", userId)
                .query((rs, i) -> Optional.ofNullable(rs.getDate(1)).map(Date::toLocalDate))
                .single();
    }

    /**
     * Earned income for each day in [from, to] that has any: income categories except interest,
     * dividends, and tax refunds. One query for the whole range, so a replay over years doesn't ask
     * once per day.
     */
    public NavigableMap<LocalDate, BigDecimal> incomeByDay(
            UUID userId, LocalDate from, LocalDate to) {
        return byDay(
                """
                select t.date, sum(t.amount)::numeric(14,2) as total
                """
                        + COUNTED_ROWS
                        + """
                          and t.date >= :from and t.date <= :to
                          and t.category_id in (
                              select id from categories
                              where kind = 'income'
                                and key not in ('income.interest', 'income.dividends',
                                                'income.tax_refund'))
                        group by t.date
                        """,
                userId,
                from,
                to);
    }

    /**
     * Money seen moving into investments for each day in [from, to] that has any: outflows
     * categorized as an investment transfer, from an account that isn't itself an investment,
     * retirement, or HSA account (a move between those isn't new investing). Left out are those
     * paired into an account whose entered monthly contribution counts instead: the same accounts
     * {@link #monthlyContributions} adds up.
     */
    public NavigableMap<LocalDate, BigDecimal> investedByDay(
            UUID userId, LocalDate from, LocalDate to) {
        return byDay(
                """
                select t.date, sum(-t.amount)::numeric(14,2) as total
                """
                        + COUNTED_ROWS
                        + """
                          and t.date >= :from and t.date <= :to
                          and t.amount < 0
                          and a.kind not in ('investment', 'retirement', 'hsa')
                          and t.category_id = (
                              select id from categories
                              where key = 'transfer.investment')
                          and not exists (
                              select 1
                              from transactions p
                              join counted_accounts pa
                                on pa.id = p.account_id and pa.user_id = p.user_id
                              where p.id = t.transfer_pair_id
                                and p.user_id = t.user_id
                                and pa.currency = u.home_currency
                                and pa.closed_on is null
                                and pa.kind in ('investment', 'retirement', 'hsa')
                                and pa.monthly_contribution is not null)
                        group by t.date
                        """,
                userId,
                from,
                to);
    }

    /**
     * The counted, open, linked accounts whose connection needs attention or hasn't synced since
     * {@code cutoff}. A connection that has never synced counts from when it was created. Manual
     * and imported accounts have no connection, so they are never stale, and neither is anything on
     * a removed connection.
     */
    public Set<UUID> staleAccountIds(UUID userId, Instant cutoff) {
        return Set.copyOf(
                jdbcClient
                        .sql(
                                """
                                select a.id
                                from counted_accounts a
                                join connections c on c.id = a.connection_id
                                where a.user_id = :userId
                                  and a.closed_on is null
                                  and a.source = 'provider'
                                  and (c.status in ('needs_reconnect', 'revoked')
                                       or (c.status = 'active'
                                           and coalesce(c.last_successful_update, c.created_at)
                                               < :cutoff))
                                """)
                        .param("userId", userId)
                        .param("cutoff", Timestamp.from(cutoff))
                        .query(UUID.class)
                        .list());
    }

    /** The entered monthly contributions of counted, open investment accounts, added up. */
    public BigDecimal monthlyContributions(UUID userId) {
        return jdbcClient
                .sql(
                        """
                        select coalesce(sum(a.monthly_contribution), 0)::numeric(14,2)
                        from counted_accounts a
                        join users u on u.id = a.user_id
                        where a.user_id = :userId
                          and a.currency = u.home_currency
                          and a.closed_on is null
                          and a.kind in ('investment', 'retirement', 'hsa')
                          and a.monthly_contribution is not null
                        """)
                .param("userId", userId)
                .query(BigDecimal.class)
                .single();
    }

    /**
     * Each account's snapshot on each day in [from, to] (raw, debts positive). A day with no rows
     * is absent, and so is an account with no row that day.
     */
    public Map<LocalDate, Map<UUID, BigDecimal>> balancesByDay(
            UUID userId, LocalDate from, LocalDate to) {
        Map<LocalDate, Map<UUID, BigDecimal>> balances = new HashMap<>();
        jdbcClient
                .sql(
                        """
                        select s.date, s.account_id, s.balance
                        from balance_snapshots s
                        where s.user_id = :userId and s.date >= :from and s.date <= :to
                        """)
                .param("userId", userId)
                .param("from", from)
                .param("to", to)
                .query(
                        rs -> {
                            balances.computeIfAbsent(
                                            rs.getDate("date").toLocalDate(), d -> new HashMap<>())
                                    .put(
                                            rs.getObject("account_id", UUID.class),
                                            rs.getBigDecimal("balance"));
                        });
        return balances;
    }

    // A TreeMap keeps its keys sorted, so a caller can take the slice of days in a window.
    private NavigableMap<LocalDate, BigDecimal> byDay(
            String sql, UUID userId, LocalDate from, LocalDate to) {
        NavigableMap<LocalDate, BigDecimal> totals = new TreeMap<>();
        jdbcClient
                .sql(sql)
                .param("userId", userId)
                .param("from", from)
                .param("to", to)
                .query(
                        rs -> {
                            totals.put(rs.getDate("date").toLocalDate(), rs.getBigDecimal("total"));
                        });
        return totals;
    }
}
