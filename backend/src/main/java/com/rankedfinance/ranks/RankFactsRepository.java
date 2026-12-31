package com.rankedfinance.ranks;

import com.rankedfinance.common.Visibility;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Collection;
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
 * Spending, income, and investing facts for the rank rules. Every method scopes to the household
 * and reads its counted, shared accounts only: shared (a private account counts in no household
 * total, see {@link Visibility}), no open duplicate question (the {@code counted_accounts} view),
 * the household's home currency, and not dated after the account closed. Pending rows and split
 * parents are left out, as in {@code monthly_totals}.
 */
@Repository
public class RankFactsRepository {

    // Shared by the transaction queries. A split parent is skipped because its lines count instead.
    private static final String COUNTED_ROWS =
            """
            from transactions t
            join counted_accounts a on a.id = t.account_id and a.household_id = t.household_id
            join households h on h.id = t.household_id
            where t.household_id = :householdId
              and %s
              and a.currency = h.home_currency
              and not (a.closed_on is not null and t.date > a.closed_on)
              and t.pending = false
              and not exists (select 1 from transactions c where c.parent_transaction_id = t.id)
            """
                    .formatted(Visibility.SHARED_ONLY);

    private static final String BALANCES_ON_DATES =
            """
            select s.date, s.account_id, s.balance
            from balance_snapshots s
            join accounts a on a.id = s.account_id
            where s.household_id = :householdId and s.date in (:dates)
              and %s
            """
                    .formatted(Visibility.SHARED_ONLY);

    private final JdbcClient jdbcClient;

    public RankFactsRepository(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    /**
     * The date of the oldest posted transaction on a counted account. Ordered with a limit rather
     * than {@code min()}, so Postgres walks the (household_id, date) index from the oldest row and
     * stops at the first that counts, instead of reading every row of the household.
     */
    public Optional<LocalDate> earliestTransaction(UUID householdId) {
        return jdbcClient
                .sql("select t.date " + COUNTED_ROWS + " order by t.date limit 1")
                .param("householdId", householdId)
                .query((rs, i) -> rs.getDate(1).toLocalDate())
                .optional();
    }

    /**
     * Money seen moving into investments for each day in [from, to] that has any: outflows
     * categorized as an investment transfer, from an account that isn't itself an investment,
     * retirement, or HSA account (a move between those isn't new investing). Entered monthly
     * contributions ({@link #monthlyContributions}) are money outside your bank and are added on
     * top of these, never in place of them.
     */
    public NavigableMap<LocalDate, BigDecimal> investedByDay(
            UUID householdId, LocalDate from, LocalDate to) {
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
                        group by t.date
                        """,
                householdId,
                from,
                to);
    }

    /**
     * The counted, open, linked accounts whose connection needs attention or hasn't synced since
     * {@code cutoff}. A connection that has never synced counts from when it was created. Manual
     * and imported accounts have no connection, so they are never stale, and neither is anything on
     * a removed connection.
     */
    public Set<UUID> staleAccountIds(UUID householdId, Instant cutoff) {
        return Set.copyOf(
                jdbcClient
                        .sql(
                                """
                                select a.id
                                from counted_accounts a
                                join connections c on c.id = a.connection_id
                                where a.household_id = :householdId
                                  and %s
                                  and a.closed_on is null
                                  and a.source = 'provider'
                                  and (c.status in ('needs_reconnect', 'revoked')
                                       or (c.status = 'active'
                                           and coalesce(c.last_successful_update, c.created_at)
                                               < :cutoff))
                                """
                                        .formatted(Visibility.SHARED_ONLY))
                        .param("householdId", householdId)
                        .param("cutoff", Timestamp.from(cutoff))
                        .query(UUID.class)
                        .list());
    }

    /** The entered monthly contributions of counted, open investment accounts, added up. */
    public BigDecimal monthlyContributions(UUID householdId) {
        return jdbcClient
                .sql(
                        """
                        select coalesce(sum(a.monthly_contribution), 0)::numeric(14,2)
                        from counted_accounts a
                        join households h on h.id = a.household_id
                        where a.household_id = :householdId
                          and %s
                          and a.currency = h.home_currency
                          and a.closed_on is null
                          and a.kind in ('investment', 'retirement', 'hsa')
                          and a.monthly_contribution is not null
                        """
                                .formatted(Visibility.SHARED_ONLY))
                .param("householdId", householdId)
                .query(BigDecimal.class)
                .single();
    }

    /**
     * Each account's snapshot on each day in [from, to] (raw, debts positive). A day with no rows
     * is absent, and so is an account with no row that day.
     */
    public Map<LocalDate, Map<UUID, BigDecimal>> balancesByDay(
            UUID householdId, LocalDate from, LocalDate to) {
        Map<LocalDate, Map<UUID, BigDecimal>> balances = new HashMap<>();
        jdbcClient
                .sql(
                        """
                        select s.date, s.account_id, s.balance
                        from balance_snapshots s
                        join accounts a on a.id = s.account_id
                        where s.household_id = :householdId and s.date >= :from and s.date <= :to
                          and %s
                        """
                                .formatted(Visibility.SHARED_ONLY))
                .param("householdId", householdId)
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

    /**
     * The same as {@link #balancesByDay} for a few separate days, reading only those days' rows: a
     * year's first and last day, say, without the days between.
     */
    public Map<LocalDate, Map<UUID, BigDecimal>> balancesOnDates(
            UUID householdId, Collection<LocalDate> dates) {
        Map<LocalDate, Map<UUID, BigDecimal>> balances = new HashMap<>();
        if (dates.isEmpty()) {
            return balances;
        }
        jdbcClient
                .sql(BALANCES_ON_DATES)
                .param("householdId", householdId)
                .param("dates", Set.copyOf(dates))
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
            String sql, UUID householdId, LocalDate from, LocalDate to) {
        NavigableMap<LocalDate, BigDecimal> totals = new TreeMap<>();
        jdbcClient
                .sql(sql)
                .param("householdId", householdId)
                .param("from", from)
                .param("to", to)
                .query(
                        rs -> {
                            totals.put(rs.getDate("date").toLocalDate(), rs.getBigDecimal("total"));
                        });
        return totals;
    }
}
