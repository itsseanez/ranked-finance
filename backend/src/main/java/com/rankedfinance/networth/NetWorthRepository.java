package com.rankedfinance.networth;

import com.rankedfinance.common.Visibility;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Optional;
import java.util.TreeMap;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Net worth read from the daily snapshots. Counted means: shared with the household
 * (Visibility.SHARED_ONLY; or, for Just me, owned by one person, private ones included), in
 * counted_accounts (no open duplicate question), in the home currency, and not closed on that day.
 * Every method scopes to the household; the one per-account read also applies the viewer's
 * visibility rule.
 */
@Repository
public class NetWorthRepository {

    // Debts are negated in SQL so the sum is the net worth. The date filter keeps every
    // "step"-th day counting back from :anchor (step 1 is every day).
    // The same rule as AccountGroups.of (a test keeps the two equal): a debt with no type is a
    // loan.
    // Just me: the accounts one person owns, private ones included. A predicate, never a list of
    // ids, so owning nothing returns nothing.
    private static final String OWNED = "a.owner_user_id = :ownerId";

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

    private static final String HISTORY = history(Visibility.SHARED_ONLY);

    /** HISTORY for one person's own accounts (Home's Just me), private ones included. */
    private static final String HISTORY_OWNED = history(OWNED);

    private static String history(String accountCondition) {
        return """
            select s.date,
                   sum(case when a.kind = 'debt' then -s.balance else s.balance end) as value,
                   bool_or(s.derived) as derived
            from balance_snapshots s
            join counted_accounts a on a.id = s.account_id
            where s.household_id = :householdId
              and a.household_id = :householdId
              and %s
              and a.currency = :currency
              and (a.closed_on is null or s.date < a.closed_on)
              and s.date >= cast(:from as date)
              and s.date <= cast(:anchor as date)
              and mod(cast(:anchor as date) - s.date, :step) = 0
              and (cast(:group as text) is null or %s = :group)
            group by s.date
            order by s.date
            """
                .formatted(accountCondition, GROUP_SQL);
    }

    // Same counting rules as HISTORY, one row per day and group (GROUP_SQL, the panel's groups),
    // debts negated. The month-end filter keeps each calendar month's last day, plus the range's
    // end.
    private static final String BY_TYPE = byType(Visibility.SHARED_ONLY);

    /** BY_TYPE for one person's own accounts (Reports' Just me), private ones included. */
    private static final String BY_TYPE_OWNED = byType(OWNED);

    private static String byType(String accountCondition) {
        return """
            select s.date, %s as group_key,
                   sum(case when a.kind = 'debt' then -s.balance else s.balance end) as value
            from balance_snapshots s
            join counted_accounts a on a.id = s.account_id
            where s.household_id = :householdId
              and a.household_id = :householdId
              and %s
              and a.currency = :currency
              and (a.closed_on is null or s.date < a.closed_on)
              and s.date >= cast(:from as date)
              and s.date <= cast(:to as date)
              and (not :monthEnds
                   or s.date = cast(:to as date)
                   or s.date = cast(date_trunc('month', s.date) + interval '1 month - 1 day' as date))
            group by s.date, group_key
            order by s.date, group_key
            """
                .formatted(GROUP_SQL, accountCondition);
    }

    // Raw (unsigned) balances: the service decides which accounts count today and applies the debt
    // sign, so both sides of "this week" use the same set.
    private static final String BALANCES_ON =
            """
            select s.account_id, s.balance
            from balance_snapshots s
            where s.household_id = :householdId
              and s.date = :date
            """;

    // The range for every account the viewer sees, then one carry-in row per account: the latest
    // snapshot before
    // :from. "cross join lateral" runs the subquery once per account (like a map over accounts),
    // so each carry-in is one step down the (account_id, date) primary key, not a scan of history.
    private static final String ACCOUNT_SNAPSHOTS =
            """
            select s.account_id, s.date, s.balance
            from balance_snapshots s
            join accounts a on a.id = s.account_id
            where s.household_id = :householdId
              and a.household_id = :householdId
              and %1$s
              and s.date >= cast(:from as date)
              and s.date <= cast(:to as date)
            union all
            select a.id, prior.date, prior.balance
            from accounts a
            cross join lateral (
                select p.date, p.balance
                from balance_snapshots p
                where p.account_id = a.id
                  and p.household_id = :householdId
                  and p.date < cast(:from as date)
                order by p.date desc
                limit 1
            ) prior
            where a.household_id = :householdId
              and %1$s
            """
                    .formatted(Visibility.VISIBLE_TO_VIEWER);

    // Raw balances (debts stay positive), with history's counting rules, every group in one pass.
    private static final String GROUP_DAYS = groupDays(Visibility.SHARED_ONLY);

    /** GROUP_DAYS for one person's own accounts (Home's Just me), private ones included. */
    private static final String GROUP_DAYS_OWNED = groupDays(OWNED);

    private static String groupDays(String accountCondition) {
        return """
            select s.date, %s as group_key, sum(s.balance) as value
            from balance_snapshots s
            join counted_accounts a on a.id = s.account_id
            where s.household_id = :householdId
              and a.household_id = :householdId
              and %s
              and a.currency = :currency
              and (a.closed_on is null or s.date < a.closed_on)
              and s.date >= cast(:from as date)
              and s.date <= cast(:to as date)
            group by s.date, group_key
            """
                .formatted(GROUP_SQL, accountCondition);
    }

    // Ordered with a limit rather than min(), so Postgres walks the (household_id, date) index from
    // the oldest day and stops at the first row that counts.
    private static final String EARLIEST = earliest(Visibility.SHARED_ONLY);

    /** EARLIEST for one person's own accounts (Reports' Just me), private ones included. */
    private static final String EARLIEST_OWNED = earliest(OWNED);

    private static String earliest(String accountCondition) {
        return """
            select s.date
            from balance_snapshots s
            join counted_accounts a on a.id = s.account_id
            where s.household_id = :householdId
              and a.household_id = :householdId
              and %s
              and a.currency = :currency
              and (a.closed_on is null or s.date < a.closed_on)
            order by s.date
            limit 1
            """
                .formatted(accountCondition);
    }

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
            UUID householdId,
            String currency,
            LocalDate from,
            LocalDate anchor,
            int step,
            String group) {
        return history(householdId, null, currency, from, anchor, step, group);
    }

    /**
     * The same, for the accounts {@code ownerId} owns (private ones included) instead of the
     * household's shared accounts; a null {@code ownerId} is the household's.
     */
    public List<Day> history(
            UUID householdId,
            UUID ownerId,
            String currency,
            LocalDate from,
            LocalDate anchor,
            int step,
            String group) {
        var sql = jdbcClient.sql(ownerId == null ? HISTORY : HISTORY_OWNED);
        if (ownerId != null) {
            sql = sql.param("ownerId", ownerId);
        }
        return sql.param("householdId", householdId)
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
     * Each of the viewer's visible accounts' snapshots from {@code from} through {@code to}, plus
     * its last snapshot before {@code from} (the value carried into the first day). Raw balances,
     * own currency.
     */
    public Map<UUID, NavigableMap<LocalDate, BigDecimal>> accountSnapshots(
            UUID householdId, UUID viewerId, LocalDate from, LocalDate to) {
        Map<UUID, NavigableMap<LocalDate, BigDecimal>> result = new HashMap<>();
        jdbcClient
                .sql(ACCOUNT_SNAPSHOTS)
                .param("householdId", householdId)
                .param("viewerId", viewerId)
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
            UUID householdId, String currency, LocalDate from, LocalDate to) {
        return groupDays(householdId, null, currency, from, to);
    }

    /** The same, for the accounts {@code ownerId} owns; a null {@code ownerId} is the household. */
    public Map<String, NavigableMap<LocalDate, BigDecimal>> groupDays(
            UUID householdId, UUID ownerId, String currency, LocalDate from, LocalDate to) {
        Map<String, NavigableMap<LocalDate, BigDecimal>> result = new HashMap<>();
        var sql = jdbcClient.sql(ownerId == null ? GROUP_DAYS : GROUP_DAYS_OWNED);
        if (ownerId != null) {
            sql = sql.param("ownerId", ownerId);
        }
        sql.param("householdId", householdId)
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

    /** One day's value for one AccountGroups key (debts negative). */
    public record TypeDay(LocalDate date, String group, BigDecimal value) {}

    /**
     * Net worth per AccountGroups key from {@code from} through {@code to}, debts negative. With
     * {@code monthEnds}, only each month's last day with data and {@code to} are returned.
     */
    public List<TypeDay> byTypeBetween(
            UUID householdId, String currency, LocalDate from, LocalDate to, boolean monthEnds) {
        return byTypeBetween(householdId, null, currency, from, to, monthEnds);
    }

    /**
     * The same, for the accounts {@code ownerId} owns (private ones included) instead of the
     * household's shared accounts; a null {@code ownerId} is the household's.
     */
    public List<TypeDay> byTypeBetween(
            UUID householdId,
            UUID ownerId,
            String currency,
            LocalDate from,
            LocalDate to,
            boolean monthEnds) {
        var sql = jdbcClient.sql(ownerId == null ? BY_TYPE : BY_TYPE_OWNED);
        if (ownerId != null) {
            sql = sql.param("ownerId", ownerId);
        }
        return sql.param("householdId", householdId)
                .param("currency", currency)
                .param("from", from)
                .param("to", to)
                .param("monthEnds", monthEnds)
                .query(
                        (rs, i) ->
                                new TypeDay(
                                        rs.getDate("date").toLocalDate(),
                                        rs.getString("group_key"),
                                        rs.getBigDecimal("value")))
                .list();
    }

    /**
     * The first day with a counted balance: the household's shared accounts, or the ones {@code
     * ownerId} owns. Empty with none.
     */
    public Optional<LocalDate> earliestDate(UUID householdId, UUID ownerId, String currency) {
        var sql = jdbcClient.sql(ownerId == null ? EARLIEST : EARLIEST_OWNED);
        if (ownerId != null) {
            sql = sql.param("ownerId", ownerId);
        }
        return sql.param("householdId", householdId)
                .param("currency", currency)
                .query((rs, i) -> rs.getDate("date").toLocalDate())
                .optional();
    }

    /**
     * Each of the household's accounts' balance on one day (raw, debts positive), for the accounts
     * with a row. The caller keeps only the accounts it counts.
     */
    public Map<UUID, BigDecimal> balancesOn(UUID householdId, LocalDate date) {
        Map<UUID, BigDecimal> balances = new HashMap<>();
        jdbcClient
                .sql(BALANCES_ON)
                .param("householdId", householdId)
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
