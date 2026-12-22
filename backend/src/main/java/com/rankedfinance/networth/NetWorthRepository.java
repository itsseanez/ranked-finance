package com.rankedfinance.networth;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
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
    // The same rule as AccountGroups.of (a test keeps the two equal): a debt with no type is a
    // loan.
    private static final String GROUP_SQL =
            """
            case a.kind
                when 'cash' then 'cash'
                when 'investment' then 'investments'
                when 'retirement' then 'investments'
                when 'hsa' then 'investments'
                when 'crypto' then 'investments'
                when 'debt' then case when a.debt_type = 'card' then 'credit_cards' else 'loans' end
                else 'property'
            end""";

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
              and (cast(:group as text) is null or %s = :group)
            group by s.date
            order by s.date
            """
                    .formatted(GROUP_SQL);

    // Raw (unsigned) balances: the service decides which accounts count today and applies the debt
    // sign, so both sides of "this week" use the same set.
    private static final String BALANCES_ON =
            """
            select s.account_id, s.balance
            from balance_snapshots s
            where s.user_id = :userId
              and s.date = :date
            """;

    private final JdbcClient jdbcClient;

    public NetWorthRepository(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    /** One day of history: the date, the net worth that day, and whether any of it was derived. */
    public record Day(LocalDate date, BigDecimal value, boolean derived) {}

    /**
     * Days from {@code from} through {@code anchor}, every {@code step} days back from anchor;
     * {@code group} (an AccountGroups key) limits it to one group, null means all.
     */
    public List<Day> history(
            UUID userId,
            String currency,
            LocalDate from,
            LocalDate anchor,
            int step,
            String group) {
        return jdbcClient
                .sql(HISTORY)
                .param("userId", userId)
                .param("currency", currency)
                .param("from", from)
                .param("anchor", anchor)
                .param("step", step)
                .param("group", group, java.sql.Types.VARCHAR)
                .query(
                        (rs, i) ->
                                new Day(
                                        rs.getDate("date").toLocalDate(),
                                        rs.getBigDecimal("value"),
                                        rs.getBoolean("derived")))
                .list();
    }

    /** Each account's balance on one day (raw, debts positive), for the accounts with a row. */
    public Map<UUID, BigDecimal> balancesOn(UUID userId, LocalDate date) {
        Map<UUID, BigDecimal> balances = new HashMap<>();
        jdbcClient
                .sql(BALANCES_ON)
                .param("userId", userId)
                .param("date", date)
                .query(
                        (rs, i) -> {
                            balances.put(
                                    rs.getObject("account_id", UUID.class),
                                    rs.getBigDecimal("balance"));
                            return null;
                        })
                .list();
        return balances;
    }
}
