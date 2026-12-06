package com.rankedfinance.categories;

import java.math.BigDecimal;
import java.sql.Date;
import java.time.YearMonth;
import java.util.List;
import java.util.Set;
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

    /** One category's total for a month. Money out is negative, as in {@code transactions}. */
    public record MonthTotal(String categoryKey, CategoryKind kind, BigDecimal amount) {}

    /** Spending is a positive number (money out); transfers count as neither. */
    public record SpendingAndIncome(BigDecimal spending, BigDecimal income) {}

    private final JdbcClient jdbcClient;

    public MonthlyTotalsRepository(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    /**
     * Rebuilds the user's rows for these months. {@code @Transactional} joins the caller's
     * transaction when there is one (the sync's, before it commits) and otherwise opens its own, so
     * the delete and the insert always succeed or fail together.
     */
    @Transactional
    public void recompute(UUID userId, Set<YearMonth> months) {
        if (months.isEmpty()) {
            return;
        }
        List<Date> firsts = months.stream().map(m -> Date.valueOf(m.atDay(1))).toList();
        jdbcClient
                .sql("delete from monthly_totals where user_id = :userId and month in (:months)")
                .param("userId", userId)
                .param("months", firsts)
                .update();
        // Left out: pending rows (they never count), split parents (their lines count instead), and
        // rows dated after their account closed. Rows of possible-duplicate accounts stay in:
        // their transactions move to the manual account on merge.
        // A row with no category (one that slipped past the pipeline) counts as Uncategorized
        // rather than being dropped silently.
        jdbcClient
                .sql(
                        """
                        insert into monthly_totals (user_id, month, category_id, amount)
                        select t.user_id,
                               date_trunc('month', t.date)::date,
                               coalesce(t.category_id,
                                        (select id from categories where key = 'uncategorized')),
                               sum(t.amount)
                        from transactions t
                        join accounts a on a.id = t.account_id and a.user_id = t.user_id
                        where t.user_id = :userId
                          and date_trunc('month', t.date)::date in (:months)
                          and t.pending = false
                          and not exists (
                              select 1 from transactions c where c.parent_transaction_id = t.id)
                          and not (a.closed_on is not null and t.date > a.closed_on)
                        group by 1, 2, 3
                        """)
                .param("userId", userId)
                .param("months", firsts)
                .update();
    }

    public List<MonthTotal> forMonth(UUID userId, YearMonth month) {
        return jdbcClient
                .sql(
                        """
                        select c.key, c.kind, m.amount
                        from monthly_totals m
                        join categories c on c.id = m.category_id
                        where m.user_id = :userId and m.month = :month
                        order by c.position, c.key
                        """)
                .param("userId", userId)
                .param("month", Date.valueOf(month.atDay(1)))
                .query(
                        (rs, rowNum) ->
                                new MonthTotal(
                                        rs.getString("key"),
                                        CategoryKind.fromDb(rs.getString("kind")),
                                        rs.getBigDecimal("amount")))
                .list();
    }

    /** Zeros (scale 2) when the month has no rows. */
    public SpendingAndIncome summary(UUID userId, YearMonth month) {
        return jdbcClient
                .sql(
                        """
                        select coalesce(-sum(m.amount) filter (where c.kind = 'spending'), 0)
                                   ::numeric(14,2) as spending,
                               coalesce(sum(m.amount) filter (where c.kind = 'income'), 0)
                                   ::numeric(14,2) as income
                        from monthly_totals m
                        join categories c on c.id = m.category_id
                        where m.user_id = :userId and m.month = :month
                        """)
                .param("userId", userId)
                .param("month", Date.valueOf(month.atDay(1)))
                .query(
                        (rs, rowNum) ->
                                new SpendingAndIncome(
                                        rs.getBigDecimal("spending"), rs.getBigDecimal("income")))
                .single();
    }
}
