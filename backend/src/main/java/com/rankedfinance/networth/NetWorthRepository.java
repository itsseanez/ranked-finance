package com.rankedfinance.networth;

import com.rankedfinance.accounts.AccountKind;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.TreeMap;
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

    // Same counting rules as HISTORY, one row per day and account kind. The month-end filter keeps
    // each calendar month's last day, plus the range's end.
    private static final String BY_TYPE =
            """
            select s.date, a.kind,
                   sum(case when a.kind = 'debt' then -s.balance else s.balance end) as value
            from balance_snapshots s
            join counted_accounts a on a.id = s.account_id
            where s.user_id = :userId
              and a.user_id = :userId
              and a.currency = :currency
              and (a.closed_on is null or s.date < a.closed_on)
              and s.date >= cast(:from as date)
              and s.date <= cast(:to as date)
              and (not :monthEnds
                   or s.date = cast(:to as date)
                   or s.date = cast(date_trunc('month', s.date) + interval '1 month - 1 day' as date))
            group by s.date, a.kind
            order by s.date, a.kind
            """;

    // Raw (unsigned) balances: the service decides which accounts count today and applies the debt
    // sign, so both sides of "this week" use the same set.
    private static final String BALANCES_ON =
            """
            select s.account_id, s.balance
            from balance_snapshots s
            where s.user_id = :userId
              and s.date = :date
            """;

    // The range for every account, then one carry-in row per account: the latest snapshot before
    // :from. "cross join lateral" runs the subquery once per account (like a map over accounts),
    // so each carry-in is one step down the (account_id, date) primary key, not a scan of history.
    private static final String ACCOUNT_SNAPSHOTS =
            """
            select s.account_id, s.date, s.balance
            from balance_snapshots s
            where s.user_id = :userId
              and s.date >= cast(:from as date)
              and s.date <= cast(:to as date)
            union all
            select a.id, prior.date, prior.balance
            from accounts a
            cross join lateral (
                select p.date, p.balance
                from balance_snapshots p
                where p.account_id = a.id
                  and p.user_id = :userId
                  and p.date < cast(:from as date)
                order by p.date desc
                limit 1
            ) prior
            where a.user_id = :userId
            """;

    // Raw balances (debts stay positive), with history's counting rules, every group in one pass.
    private static final String GROUP_DAYS =
            """
            select s.date, %s as group_key, sum(s.balance) as value
            from balance_snapshots s
            join counted_accounts a on a.id = s.account_id
            where s.user_id = :userId
              and a.user_id = :userId
              and a.currency = :currency
              and (a.closed_on is null or s.date < a.closed_on)
              and s.date >= cast(:from as date)
              and s.date <= cast(:to as date)
            group by s.date, group_key
            """
                    .formatted(GROUP_SQL);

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

    /**
     * Each of the user's accounts' snapshots from {@code from} through {@code to}, plus its last
     * snapshot before {@code from} (the value carried into the first day). Raw balances, own
     * currency.
     */
    public Map<UUID, NavigableMap<LocalDate, BigDecimal>> accountSnapshots(
            UUID userId, LocalDate from, LocalDate to) {
        Map<UUID, NavigableMap<LocalDate, BigDecimal>> result = new HashMap<>();
        jdbcClient
                .sql(ACCOUNT_SNAPSHOTS)
                .param("userId", userId)
                .param("from", from)
                .param("to", to)
                .query(
                        (rs, i) -> {
                            result.computeIfAbsent(
                                            rs.getObject("account_id", UUID.class),
                                            id -> new TreeMap<>())
                                    .put(
                                            rs.getDate("date").toLocalDate(),
                                            rs.getBigDecimal("balance"));
                            return null;
                        })
                .list();
        return result;
    }

    /**
     * Per group key, per day from {@code from} through {@code to}: the sum of the raw balances
     * (debts positive) of the accounts history counts. A day with no rows is absent.
     */
    public Map<String, NavigableMap<LocalDate, BigDecimal>> groupDays(
            UUID userId, String currency, LocalDate from, LocalDate to) {
        Map<String, NavigableMap<LocalDate, BigDecimal>> result = new HashMap<>();
        jdbcClient
                .sql(GROUP_DAYS)
                .param("userId", userId)
                .param("currency", currency)
                .param("from", from)
                .param("to", to)
                .query(
                        (rs, i) -> {
                            result.computeIfAbsent(rs.getString("group_key"), k -> new TreeMap<>())
                                    .put(
                                            rs.getDate("date").toLocalDate(),
                                            rs.getBigDecimal("value"));
                            return null;
                        })
                .list();
        return result;
    }

    /** One day's value for one Home group (cash, investments, liabilities, property). */
    public record TypeDay(LocalDate date, String group, BigDecimal value) {}

    /**
     * Net worth per Home group from {@code from} through {@code to}, debts negative. With {@code
     * monthEnds}, only each month's last day with data and {@code to} are returned.
     */
    public List<TypeDay> byTypeBetween(
            UUID userId, String currency, LocalDate from, LocalDate to, boolean monthEnds) {
        record Row(LocalDate date, AccountKind kind, BigDecimal value) {}
        Map<LocalDate, Map<String, BigDecimal>> byDay = new java.util.TreeMap<>();
        jdbcClient
                .sql(BY_TYPE)
                .param("userId", userId)
                .param("currency", currency)
                .param("from", from)
                .param("to", to)
                .param("monthEnds", monthEnds)
                .query(
                        (rs, i) ->
                                new Row(
                                        rs.getDate("date").toLocalDate(),
                                        AccountKind.valueOf(
                                                rs.getString("kind")
                                                        .toUpperCase(java.util.Locale.ROOT)),
                                        rs.getBigDecimal("value")))
                .list()
                .forEach(
                        r ->
                                byDay.computeIfAbsent(r.date(), d -> new java.util.TreeMap<>())
                                        .merge(r.kind().group(), r.value(), BigDecimal::add));
        List<TypeDay> out = new java.util.ArrayList<>();
        byDay.forEach((date, groups) -> groups.forEach((g, v) -> out.add(new TypeDay(date, g, v))));
        return out;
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
