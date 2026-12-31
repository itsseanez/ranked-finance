package com.rankedfinance.plan;

import com.rankedfinance.categories.MonthlyTotalsRepository;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * The household's earned deposits over a bounded range of dates, never its whole history. Which
 * rows count is the monthly totals' rule, so this month so far and a finished month agree; an
 * account with an open "same as" question is left out as well ({@code counted_accounts}), since its
 * deposits may be another account's.
 */
@Repository
public class IncomeDepositRepository {

    // The date range is on the raw column, so Postgres can use an index on transactions' dates.
    private static final String EARNED_DEPOSITS =
            MonthlyTotalsRepository.COUNTED_ROWS
                    + """
                      and a.id in (select ca.id from counted_accounts ca
                                   where ca.household_id = :householdId)
                      and t.date >= :from and t.date <= :to
                      and t.category_id in (select c.id from categories c
                                            where c.kind = 'income' and c.key not in (:notEarned))
                    """;

    static final String RECENT =
            """
            select t.account_id, a.name as account_name, t.date, t.amount, t.merchant,
                   t.description, t.merchant_key
            """
                    + EARNED_DEPOSITS
                    + " and t.amount > 0 order by t.date, t.id";

    // Net reversals just like monthly_totals does, clamped at 0 so a net reversal never shows
    // negative earned income.
    static final String EARNED =
            "select greatest(coalesce(sum(t.amount), 0), 0)::numeric(14,2) " + EARNED_DEPOSITS;

    private final JdbcClient jdbcClient;

    public IncomeDepositRepository(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    /** Every earned deposit from {@code from} through {@code to}, oldest first. */
    public List<IncomeDeposit> recentDeposits(UUID householdId, LocalDate from, LocalDate to) {
        return bounded(RECENT, householdId, from, to)
                .query(
                        (rs, rowNum) ->
                                new IncomeDeposit(
                                        rs.getObject("account_id", UUID.class),
                                        rs.getString("account_name"),
                                        rs.getObject("date", LocalDate.class),
                                        rs.getBigDecimal("amount"),
                                        rs.getString("merchant"),
                                        rs.getString("description"),
                                        rs.getString("merchant_key")))
                .list();
    }

    /** What those deposits add up to; 0.00 with none. */
    public BigDecimal earnedIncomeBetween(UUID householdId, LocalDate from, LocalDate to) {
        return bounded(EARNED, householdId, from, to).query(BigDecimal.class).single();
    }

    private JdbcClient.StatementSpec bounded(
            String sql, UUID householdId, LocalDate from, LocalDate to) {
        return jdbcClient
                .sql(sql)
                .param("householdId", householdId)
                .param("from", from)
                .param("to", to)
                .param("notEarned", FreeMoney.NOT_EARNED_INCOME);
    }
}
