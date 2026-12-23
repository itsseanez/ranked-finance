package com.rankedfinance.categories;

import com.rankedfinance.common.HouseholdWriteLock;
import com.rankedfinance.common.Visibility;
import java.math.BigDecimal;
import java.sql.Date;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/**
 * Precomputed per-category totals for each month, so reads never sum all history. A change
 * recomputes only the months it touched ({@code recompute}); everything else reads {@code
 * monthly_totals}.
 */
@Repository
public class MonthlyTotalsRepository {

    /**
     * The rows that count, shared by the monthly totals and the report queries so they can't drift:
     * shared accounts only (a private account counts in no household total), not pending, not a
     * split parent (its lines count), not dated after the account closed, and only accounts in the
     * household's home currency. Callers append further {@code and} conditions and need the aliases
     * {@code t} (transactions), {@code a} (accounts) and {@code h} (households), and the {@code
     * :householdId} parameter.
     */
    public static final String COUNTED_ROWS = countedRowsOf(Visibility.SHARED_ONLY);

    /**
     * {@link #COUNTED_ROWS} with another account condition (on {@code a}) in place of "shared
     * only", for Reports' Just me view ({@code a.owner_user_id = :ownerId}). Everything else about
     * which rows count stays the same.
     */
    public static String countedRowsOf(String accountCondition) {
        return """
            from transactions t
            join accounts a on a.id = t.account_id and a.household_id = t.household_id
            join households h on h.id = t.household_id
            where t.household_id = :householdId
              and %s
              and a.currency = h.home_currency
              and t.pending = false
              and not exists (
                  select 1 from transactions c where c.parent_transaction_id = t.id)
              and not (a.closed_on is not null and t.date > a.closed_on)
            """
                .formatted(accountCondition);
    }

    /** One category's total for a month. Money out is negative, as in {@code transactions}. */
    public record MonthTotal(String categoryKey, CategoryKind kind, BigDecimal amount) {}

    /** Spending is a positive number (money out); transfers count as neither. */
    public record SpendingAndIncome(BigDecimal spending, BigDecimal income) {}

    private final JdbcClient jdbcClient;
    private final HouseholdWriteLock writeLock;

    public MonthlyTotalsRepository(JdbcClient jdbcClient, HouseholdWriteLock writeLock) {
        this.jdbcClient = jdbcClient;
        this.writeLock = writeLock;
    }

    /**
     * Rebuilds the household's rows for these months. {@code @Transactional} joins the caller's
     * transaction when there is one (the sync's, before it commits) and otherwise opens its own, so
     * the delete and the insert always succeed or fail together.
     *
     * <p>Two transactions may recompute the same month at once (a Review change and a webhook
     * sync). Each takes the {@link HouseholdWriteLock}, held until its transaction ends, so the
     * second waits for the first to commit and then rebuilds from what the first saved instead of
     * failing on the primary key. Writers take that lock first, so here it is usually a re-entrant
     * no-op.
     */
    @Transactional
    public void recompute(UUID householdId, Set<YearMonth> months) {
        if (months.isEmpty()) {
            return;
        }
        writeLock.lock(householdId);
        List<Date> firsts = months.stream().map(m -> Date.valueOf(m.atDay(1))).toList();
        jdbcClient
                .sql(
                        "delete from monthly_totals where household_id = :householdId"
                                + " and month in (:months)")
                .param("householdId", householdId)
                .param("months", firsts)
                .update();
        // Left out: private accounts (they count in no household total), pending rows (they never
        // count), split parents (their lines count instead),
        // rows dated after their account closed, and accounts outside the home currency (their
        // amounts can't be added 1:1; they wait for currency support, as in net worth). Rows of
        // possible-duplicate accounts stay in:
        // their transactions move to the manual account on merge.
        // A row with no category (one that slipped past the pipeline) counts as Uncategorized
        // rather than being dropped silently.
        List<YearMonth> ordered = months.stream().sorted().toList();
        var insert = jdbcClient.sql(insertSql(ordered.size())).param("householdId", householdId);
        for (int i = 0; i < ordered.size(); i++) {
            insert = insert.param("s" + i, Date.valueOf(ordered.get(i).atDay(1)));
            insert = insert.param("e" + i, Date.valueOf(ordered.get(i).plusMonths(1).atDay(1)));
        }
        insert.update();
    }

    // The month filter is a range on the raw date column (one range per month) so Postgres can use
    // the (household_id, date) index; date_trunc appears only in the select and group by.
    static String insertSql(int monthCount) {
        StringBuilder ranges = new StringBuilder();
        for (int i = 0; i < monthCount; i++) {
            if (i > 0) {
                ranges.append(" or ");
            }
            ranges.append("(t.date >= :s%d and t.date < :e%d)".formatted(i, i));
        }
        return """
                insert into monthly_totals (household_id, month, category_id, amount)
                select t.household_id,
                       date_trunc('month', t.date)::date,
                       coalesce(t.category_id,
                                (select id from categories where key = 'uncategorized')),
                       sum(t.amount)
                """
                + COUNTED_ROWS
                + """
                  and (%s)
                group by 1, 2, 3
                """
                        .formatted(ranges);
    }

    /**
     * The months in which the household has transactions on an account outside its home currency.
     * Totals stored for those months may predate the home-currency rule.
     */
    public Set<YearMonth> otherCurrencyMonths(UUID householdId) {
        Set<YearMonth> months = new HashSet<>();
        jdbcClient
                .sql(
                        """
                        select distinct date_trunc('month', t.date)::date as month
                        from transactions t
                        join accounts a on a.id = t.account_id and a.household_id = t.household_id
                        join households h on h.id = t.household_id
                        where t.household_id = :householdId and a.currency <> h.home_currency
                        """)
                .param("householdId", householdId)
                .query(
                        rs -> {
                            months.add(YearMonth.from(rs.getDate("month").toLocalDate()));
                        });
        return months;
    }

    public List<MonthTotal> forMonth(UUID householdId, YearMonth month) {
        return jdbcClient
                .sql(
                        """
                        select c.key, c.kind, m.amount
                        from monthly_totals m
                        join categories c on c.id = m.category_id
                        where m.household_id = :householdId and m.month = :month
                        order by c.position, c.key
                        """)
                .param("householdId", householdId)
                .param("month", Date.valueOf(month.atDay(1)))
                .query(
                        (rs, rowNum) ->
                                new MonthTotal(
                                        rs.getString("key"),
                                        CategoryKind.fromDb(rs.getString("kind")),
                                        rs.getBigDecimal("amount")))
                .list();
    }

    /**
     * Every month from {@code from} through {@code to}, in one query; months with no rows are
     * absent.
     */
    public Map<YearMonth, List<MonthTotal>> forMonths(
            UUID householdId, YearMonth from, YearMonth to) {
        Map<YearMonth, List<MonthTotal>> byMonth = new TreeMap<>();
        jdbcClient
                .sql(
                        """
                        select m.month, c.key, c.kind, m.amount
                        from monthly_totals m
                        join categories c on c.id = m.category_id
                        where m.household_id = :householdId and m.month >= :from and m.month <= :to
                        order by m.month, c.position, c.key
                        """)
                .param("householdId", householdId)
                .param("from", Date.valueOf(from.atDay(1)))
                .param("to", Date.valueOf(to.atDay(1)))
                .query(
                        (rs, rowNum) ->
                                byMonth.computeIfAbsent(
                                                YearMonth.from(rs.getDate("month").toLocalDate()),
                                                m -> new ArrayList<>())
                                        .add(
                                                new MonthTotal(
                                                        rs.getString("key"),
                                                        CategoryKind.fromDb(rs.getString("kind")),
                                                        rs.getBigDecimal("amount"))))
                .list();
        return byMonth;
    }

    /** Zeros (scale 2) when the month has no rows. */
    public SpendingAndIncome summary(UUID householdId, YearMonth month) {
        return jdbcClient
                .sql(
                        """
                        select coalesce(-sum(m.amount) filter (where c.kind = 'spending'), 0)
                                   ::numeric(14,2) as spending,
                               coalesce(sum(m.amount) filter (where c.kind = 'income'), 0)
                                   ::numeric(14,2) as income
                        from monthly_totals m
                        join categories c on c.id = m.category_id
                        where m.household_id = :householdId and m.month = :month
                        """)
                .param("householdId", householdId)
                .param("month", Date.valueOf(month.atDay(1)))
                .query(
                        (rs, rowNum) ->
                                new SpendingAndIncome(
                                        rs.getBigDecimal("spending"), rs.getBigDecimal("income")))
                .single();
    }
}
