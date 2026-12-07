package com.rankedfinance.ranks;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Date;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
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
     * Earned income dated in [from, to]: income categories except interest, dividends, and tax
     * refunds.
     */
    public BigDecimal income(UUID userId, LocalDate from, LocalDate to) {
        return jdbcClient
                .sql(
                        """
                        select coalesce(sum(t.amount), 0)::numeric(14,2)
                        """
                                + COUNTED_ROWS
                                + """
                                  and t.date >= :from and t.date <= :to
                                  and t.category_id in (
                                      select id from categories
                                      where kind = 'income'
                                        and key not in ('income.interest', 'income.dividends',
                                                        'income.tax_refund'))
                                """)
                .param("userId", userId)
                .param("from", from)
                .param("to", to)
                .query(BigDecimal.class)
                .single();
    }

    /**
     * Money put into investments in [from, to]: (a) detected outflows categorized as an investment
     * transfer, except those paired into an account that has an entered monthly contribution, plus
     * (b) the entered contributions of counted open investment accounts, scaled by the window's
     * days over 30.
     */
    public BigDecimal invested(UUID userId, LocalDate from, LocalDate to) {
        BigDecimal detected =
                jdbcClient
                        .sql(
                                """
                                select coalesce(sum(-t.amount), 0)::numeric(14,2)
                                """
                                        + COUNTED_ROWS
                                        + """
                                          and t.date >= :from and t.date <= :to
                                          and t.amount < 0
                                          and t.category_id = (
                                              select id from categories
                                              where key = 'transfer.investment')
                                          and not exists (
                                              select 1
                                              from transactions p
                                              join accounts pa on pa.id = p.account_id
                                              where p.id = t.transfer_pair_id
                                                and pa.monthly_contribution is not null)
                                        """)
                        .param("userId", userId)
                        .param("from", from)
                        .param("to", to)
                        .query(BigDecimal.class)
                        .single();
        BigDecimal monthly =
                jdbcClient
                        .sql(
                                """
                                select coalesce(sum(a.monthly_contribution), 0)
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
        long days = ChronoUnit.DAYS.between(from, to) + 1;
        BigDecimal months =
                BigDecimal.valueOf(days).divide(BigDecimal.valueOf(30), 2, RoundingMode.HALF_UP);
        BigDecimal entered = monthly.multiply(months).setScale(2, RoundingMode.HALF_UP);
        return detected.add(entered);
    }

    /** Each account's snapshot on one day (raw, debts positive), for accounts with a row. */
    public Map<UUID, BigDecimal> balancesOn(UUID userId, LocalDate asOf) {
        Map<UUID, BigDecimal> balances = new HashMap<>();
        jdbcClient
                .sql(
                        """
                        select s.account_id, s.balance
                        from balance_snapshots s
                        where s.user_id = :userId and s.date = :date
                        """)
                .param("userId", userId)
                .param("date", asOf)
                .query(
                        rs -> {
                            balances.put(
                                    rs.getObject("account_id", UUID.class),
                                    rs.getBigDecimal("balance"));
                        });
        return balances;
    }
}
