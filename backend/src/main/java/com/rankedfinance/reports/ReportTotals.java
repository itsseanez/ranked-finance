package com.rankedfinance.reports;

import com.rankedfinance.categories.CategoryKind;
import com.rankedfinance.categories.MonthlyTotalsRepository;
import com.rankedfinance.categories.TagRepository;
import com.rankedfinance.common.Visibility;
import java.math.BigDecimal;
import java.sql.Date;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * The sums the Reports page is built from (ADR 0028). Unfiltered or category-only household views
 * read the months wholly inside the range from {@code monthly_totals} and sum {@code transactions}
 * only for the days of a partly covered month at either end; account, merchant, and tag filters,
 * and Just me, sum {@code transactions} over the whole range. Every path counts the same rows,
 * through an indexed date range. The household view counts shared accounts only; Just me counts the
 * accounts the viewer owns.
 */
@Repository
public class ReportTotals {

    /** Just me's account condition: the accounts the viewer owns, private ones included. */
    static final String OWNED_BY_VIEWER = "a.owner_user_id = :ownerId";

    private static final String UNCATEGORIZED_ID =
            "(select id from categories where key = 'uncategorized')";

    /** Invested's inner predicate (on {@code t}) and outer predicate (on {@code r}). */
    static final String INVESTED_INNER =
            " and t.category_id = (select id from categories where key = 'transfer.investment')";

    static final String INVESTED_OUTER =
            " and r.amount < 0 and r.account_kind not in ('investment', 'retirement', 'hsa')";

    /**
     * Income's inner predicate (on {@code t}), letting Postgres use {@code
     * transactions_household_category_date} instead of scanning every row in the date range.
     * Uncategorized has {@code kind = 'spending'}, so every income row has an income {@code
     * category_id}.
     */
    static final String INCOME_INNER =
            " and t.category_id in (select id from categories where kind = 'income')";

    /** One day's income for one category and payer ({@code merchantKey} is null for no payer). */
    record IncomeDayRow(
            LocalDate date,
            String categoryKey,
            String merchantKey,
            String merchant,
            BigDecimal amount,
            int count) {}

    /** One month's income for one payer ({@code merchantKey} is null for no payer). */
    record IncomePayerMonthRow(
            YearMonth month, String merchantKey, String merchant, BigDecimal amount, int count) {}

    /** The most merchants one report lists. */
    static final int MAX_MERCHANTS = 50;

    private final JdbcClient jdbcClient;

    public ReportTotals(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    /**
     * One total per month and category, in month order. With no account, merchant, or tag filter,
     * whole months come from {@code monthly_totals} and partly covered edge months from {@code
     * transactions} over just their in-range days; the months don't overlap, so the parts join
     * without merging.
     */
    public List<MonthCategoryTotal> byMonthAndCategory(
            UUID householdId, ReportRange range, ReportFilter filter) {
        if (!filter.readsMonthlyTotals()) {
            return fromTransactions(householdId, range, filter);
        }
        List<MonthCategoryTotal> out = new ArrayList<>();
        Optional<ReportRange> whole = range.wholeMonthPart();
        for (ReportRange edge : range.edgeParts()) {
            if (whole.isPresent() && edge.from().isAfter(whole.get().to())) {
                out.addAll(fromMonthlyTotals(householdId, whole.get(), filter));
                whole = Optional.empty();
            }
            out.addAll(fromTransactions(householdId, edge, filter));
        }
        whole.ifPresent(w -> out.addAll(fromMonthlyTotals(householdId, w, filter)));
        return out;
    }

    private List<MonthCategoryTotal> fromMonthlyTotals(
            UUID householdId, ReportRange range, ReportFilter filter) {
        var sql = jdbcClient.sql(monthlyTotalsSql(filter));
        sql =
                sql.param("householdId", householdId)
                        .param("from", Date.valueOf(YearMonth.from(range.from()).atDay(1)))
                        .param("to", Date.valueOf(YearMonth.from(range.to()).atDay(1)));
        if (!filter.categoryKeys().isEmpty()) {
            sql = sql.param("cats", filter.categoryKeys());
        }
        return sql.query(ReportTotals::monthCategory).list();
    }

    /** The SQL of the {@code monthly_totals} read; a builder so the speed test can explain it. */
    static String monthlyTotalsSql(ReportFilter filter) {
        return """
                select m.month, c.key, c.kind, m.amount
                from monthly_totals m
                join categories c on c.id = m.category_id
                where m.household_id = :householdId and m.month >= :from and m.month <= :to
                """
                + (filter.categoryKeys().isEmpty() ? "" : " and c.key in (:cats)")
                + " order by m.month, c.position, c.key";
    }

    /** The SQL of the transactions path, for the same reason. */
    static String transactionsSql(ReportFilter filter) {
        return """
                select date_trunc('month', r.date)::date as month, c.key, c.kind,
                       sum(r.amount) as amount
                """
                + countedRows(filter, "")
                + " group by 1, c.key, c.kind, c.position"
                + " order by 1, c.position, c.key";
    }

    /** The SQL of the top-merchants read, for the same reason. */
    static String merchantsSql(ReportFilter filter) {
        return """
                select r.merchant_key, max(r.merchant) as merchant,
                       (-sum(r.amount))::numeric(14,2) as spending, count(*) as n
                """
                + countedRows(filter, "")
                + " and r.merchant_key is not null and c.kind = 'spending'"
                + " group by r.merchant_key"
                + " order by spending desc, r.merchant_key limit :limit";
    }

    /** The transactions path on its own, so a test can check it agrees with the totals table. */
    List<MonthCategoryTotal> fromTransactions(
            UUID householdId, ReportRange range, ReportFilter filter) {
        var sql = jdbcClient.sql(transactionsSql(filter));
        return bind(sql, householdId, range, filter).query(ReportTotals::monthCategory).list();
    }

    /**
     * Spending categories only, biggest first; rows with no merchant are left out. {@code limit} is
     * clamped to 1..{@value #MAX_MERCHANTS}.
     */
    public List<MerchantTotal> topMerchants(
            UUID householdId, ReportRange range, ReportFilter filter, int limit) {
        int size = Math.max(1, Math.min(limit, MAX_MERCHANTS));
        var sql = jdbcClient.sql(merchantsSql(filter));
        return bind(sql, householdId, range, filter)
                .param("limit", size)
                .query(
                        (rs, i) ->
                                new MerchantTotal(
                                        rs.getString("merchant_key"),
                                        rs.getString("merchant"),
                                        rs.getBigDecimal("spending"),
                                        rs.getInt("n")))
                .list();
    }

    /** One tag's spending. {@code color} is a key of {@code TagPalette}. */
    public record TagSpendingTotal(
            UUID id, String name, String color, BigDecimal spending, int transactionCount) {}

    /** The SQL of the per-tag spending read, for the same reason as {@link #monthlyTotalsSql}. */
    static String tagTotalsSql(ReportFilter filter) {
        return """
                select tg.id, tg.name, tg.color, (-sum(s.amount))::numeric(14,2) as spending,
                       count(*)::int as n
                from (select r.id, r.amount
                """
                + countedRows(filter, "")
                + """
                 and c.kind = 'spending') s
                join transaction_tags tt
                  on tt.transaction_id = s.id and tt.household_id = :householdId
                join tags tg on tg.id = tt.tag_id and tg.household_id = :householdId
                group by tg.id, tg.name, tg.color
                having -sum(s.amount) > 0
                order by spending desc, lower(tg.name), tg.name
                """;
    }

    /**
     * Each tag's spending over the counted rows, most first; {@code transactionCount} is the
     * spending rows behind it, refunds included. A tag whose refunds cover its spending is left
     * out. A row with two tags counts under both, so the tags don't add up to total spending.
     */
    public List<TagSpendingTotal> tagTotals(
            UUID householdId, ReportRange range, ReportFilter filter) {
        return bind(jdbcClient.sql(tagTotalsSql(filter)), householdId, range, filter)
                .query(
                        (rs, i) ->
                                new TagSpendingTotal(
                                        rs.getObject("id", UUID.class),
                                        rs.getString("name"),
                                        rs.getString("color"),
                                        rs.getBigDecimal("spending"),
                                        rs.getInt("n")))
                .list();
    }

    /**
     * Money moved into investments, as a positive number per month: the same measure as {@code
     * RankFactsRepository.investedByDay} (outflows categorized {@code transfer.investment} from an
     * account that isn't investment, retirement, or HSA).
     */
    public Map<YearMonth, BigDecimal> investedByMonth(
            UUID householdId, ReportRange range, ReportFilter filter) {
        var sql =
                jdbcClient.sql(
                        """
                        select date_trunc('month', r.date)::date as month,
                               sum(-r.amount)::numeric(14,2) as total
                        """
                                + countedRows(filter, INVESTED_INNER)
                                + INVESTED_OUTER
                                + " group by 1");
        Map<YearMonth, BigDecimal> byMonth = new TreeMap<>();
        bind(sql, householdId, range, filter)
                .query(
                        rs -> {
                            byMonth.put(
                                    YearMonth.from(rs.getDate("month").toLocalDate()),
                                    rs.getBigDecimal("total"));
                        });
        return byMonth;
    }

    /** The SQL of the per-day spending read, for the same reason as {@link #monthlyTotalsSql}. */
    static String spendingByDaySql(ReportFilter filter) {
        return """
                select r.date, (-sum(r.amount))::numeric(14,2) as spending
                """
                + countedRows(filter, "")
                + " and c.kind = 'spending'"
                + " group by r.date order by r.date";
    }

    /**
     * Spending per day (positive; a refund lowers it, so a day can be negative), counting exactly
     * the rows Spending counts, with every filter. Days with no spending rows are left out. One
     * grouped read over the (household_id, date) index's range, for the running-total chart.
     */
    public Map<LocalDate, BigDecimal> spendingByDay(
            UUID householdId, ReportRange range, ReportFilter filter) {
        var sql = jdbcClient.sql(spendingByDaySql(filter));
        Map<LocalDate, BigDecimal> byDay = new TreeMap<>();
        bind(sql, householdId, range, filter)
                .query(
                        rs -> {
                            byDay.put(
                                    rs.getDate("date").toLocalDate(), rs.getBigDecimal("spending"));
                        });
        return byDay;
    }

    /** The SQL of the per-day income and spending read, for the same reason. */
    static String flowByDaySql(ReportFilter filter) {
        return """
                select r.date,
                       coalesce(sum(r.amount) filter (where c.kind = 'income'), 0) as income,
                       coalesce(-sum(r.amount) filter (where c.kind = 'spending'), 0) as spending
                """
                + countedRows(filter, "")
                + " and c.kind in ('income', 'spending')"
                + " group by r.date order by r.date";
    }

    /**
     * Income and spending per day, in date order, counting exactly the rows the report counts, with
     * every filter. Days with neither are left out. One grouped read over the (household_id, date)
     * index's range, for the day and week buckets.
     */
    public List<DayFlow> flowByDay(UUID householdId, ReportRange range, ReportFilter filter) {
        var sql = jdbcClient.sql(flowByDaySql(filter));
        return bind(sql, householdId, range, filter)
                .query(
                        (rs, i) ->
                                new DayFlow(
                                        rs.getDate("date").toLocalDate(),
                                        rs.getBigDecimal("income"),
                                        rs.getBigDecimal("spending")))
                .list();
    }

    /** The SQL of the per-day income read, for the same reason as {@link #monthlyTotalsSql}. */
    static String incomeByDaySql(ReportFilter filter) {
        return """
                select r.date, c.key as category_key,
                       nullif(btrim(r.merchant_key), '') as merchant_key,
                       max(nullif(btrim(r.merchant), '')) as merchant,
                       sum(r.amount) as amount,
                       count(*)::int as n
                """
                + countedRows(filter, INCOME_INNER)
                + " and c.kind = 'income'"
                + " group by r.date, c.key, 3"
                + " order by r.date, c.key, 3 nulls last";
    }

    /**
     * Income per day, category, and payer ({@code merchantKey} null when blank or missing), for day
     * and week Income buckets.
     */
    List<IncomeDayRow> incomeByDay(UUID householdId, ReportRange range, ReportFilter filter) {
        var sql = jdbcClient.sql(incomeByDaySql(filter));
        return bind(sql, householdId, range, filter)
                .query(
                        (rs, i) -> {
                            String key = rs.getString("merchant_key");
                            return new IncomeDayRow(
                                    rs.getDate("date").toLocalDate(),
                                    rs.getString("category_key"),
                                    key,
                                    key == null ? null : rs.getString("merchant"),
                                    rs.getBigDecimal("amount"),
                                    rs.getInt("n"));
                        })
                .list();
    }

    /**
     * The SQL of the per-month income-by-payer read, for the same reason as {@link
     * #monthlyTotalsSql}.
     */
    static String incomeByPayerAndMonthSql(ReportFilter filter) {
        return """
                select date_trunc('month', r.date)::date as month,
                       nullif(btrim(r.merchant_key), '') as merchant_key,
                       max(nullif(btrim(r.merchant), '')) as merchant,
                       sum(r.amount) as amount,
                       count(*)::int as n
                """
                + countedRows(filter, INCOME_INNER)
                + " and c.kind = 'income'"
                + " group by 1, 2"
                + " order by 1, 2 nulls last";
    }

    /**
     * Income per month and payer ({@code merchantKey} null when blank or missing), for month and
     * year Income buckets and the By payer breakdown.
     */
    List<IncomePayerMonthRow> incomeByPayerAndMonth(
            UUID householdId, ReportRange range, ReportFilter filter) {
        var sql = jdbcClient.sql(incomeByPayerAndMonthSql(filter));
        return bind(sql, householdId, range, filter)
                .query(
                        (rs, i) -> {
                            String key = rs.getString("merchant_key");
                            return new IncomePayerMonthRow(
                                    YearMonth.from(rs.getDate("month").toLocalDate()),
                                    key,
                                    key == null ? null : rs.getString("merchant"),
                                    rs.getBigDecimal("amount"),
                                    rs.getInt("n"));
                        })
                .list();
    }

    /**
     * The date of the first posted transaction the view counts (the household's shared accounts, or
     * for Just me the viewer's own), or empty with none. It bounds the 12-month average when
     * history is shorter. A tag filter narrows it (a project's average starts with the project);
     * the account, category, and merchant filters don't. The (household_id, date) index answers it.
     */
    public Optional<LocalDate> firstDate(UUID householdId, ReportFilter filter) {
        var sql =
                jdbcClient
                        .sql(
                                "select min(t.date) from transactions t"
                                        + " join accounts a on a.id = t.account_id"
                                        + " where t.household_id = :householdId"
                                        + " and t.pending = false and "
                                        + accountCondition(filter)
                                        + tagCondition(filter))
                        .param("householdId", householdId);
        if (filter.justMe()) {
            sql = sql.param("ownerId", filter.ownerId());
        }
        if (!filter.tagIds().isEmpty()) {
            sql = sql.param("tagIds", filter.tagIds());
        }
        return sql.query(LocalDate.class).optional();
    }

    /** The first and last day with a transaction, both ends included. */
    record DateSpan(LocalDate first, LocalDate last) {}

    /** The SQL of the counted span, for the same reason as {@link #monthlyTotalsSql}. */
    static String countedSpanSql(ReportFilter filter) {
        return "select min(r.date) as first, max(r.date) as last"
                + countedRows(filter, "")
                + " and c.kind in ('income', 'spending')";
    }

    /**
     * The first and last income or spending transaction in the range that the report counts, with
     * every filter, or empty with none. Unlike {@link #firstDate} it leaves out split parents,
     * other currencies, rows after an account closed, and transfers (matching {@link #countByMonth}
     * and tag totals).
     */
    Optional<DateSpan> countedSpan(UUID householdId, ReportRange range, ReportFilter filter) {
        DateSpan span =
                bind(jdbcClient.sql(countedSpanSql(filter)), householdId, range, filter)
                        .query(
                                (rs, i) ->
                                        new DateSpan(
                                                rs.getObject("first", LocalDate.class),
                                                rs.getObject("last", LocalDate.class)))
                        .single();
        return span.first() == null ? Optional.empty() : Optional.of(span);
    }

    /** The SQL of the per-month transaction counts, for the same reason. */
    static String countByMonthSql(ReportFilter filter) {
        return "select date_trunc('month', r.date)::date as month, count(*)::int as n"
                + countedRows(filter, "")
                + " and c.kind in ('income', 'spending')"
                + " group by 1";
    }

    /** How many transactions are behind each month's income and spending. */
    Map<YearMonth, Integer> countByMonth(UUID householdId, ReportRange range, ReportFilter filter) {
        Map<YearMonth, Integer> byMonth = new TreeMap<>();
        bind(jdbcClient.sql(countByMonthSql(filter)), householdId, range, filter)
                .query(
                        rs -> {
                            byMonth.put(
                                    YearMonth.from(rs.getDate("month").toLocalDate()),
                                    rs.getInt("n"));
                        });
        return byMonth;
    }

    /** The tag filter's condition on {@code t}, starting with {@code and}, or nothing. */
    private static String tagCondition(ReportFilter filter) {
        return TagRepository.tagCondition(!filter.tagIds().isEmpty(), filter.untagged());
    }

    /** Which accounts' rows the view counts, on the alias {@code a}. */
    static String accountCondition(ReportFilter filter) {
        return filter.justMe() ? OWNED_BY_VIEWER : Visibility.SHARED_ONLY;
    }

    /**
     * The counted rows in the date range (and the account, merchant, and tag filters, and for Just
     * me the viewer's own accounts) as {@code r}, each with its category (no category counts as
     * uncategorized) joined as {@code c}, ending in a {@code where} so callers can append {@code
     * and} conditions. {@code r.id} is the transaction. The date filter is on the raw column so the
     * (household_id, date) index can serve it.
     */
    static String countedRows(ReportFilter filter, String innerExtra) {
        StringBuilder inner = new StringBuilder();
        inner.append(
                """
                select t.id, t.date, t.amount, t.merchant, t.merchant_key, a.kind as account_kind,
                       coalesce(t.category_id, %s) as category_id
                """
                        .formatted(UNCATEGORIZED_ID));
        inner.append(
                filter.justMe()
                        ? MonthlyTotalsRepository.countedRowsOf(OWNED_BY_VIEWER)
                        : MonthlyTotalsRepository.COUNTED_ROWS);
        inner.append(" and t.date >= :from and t.date <= :to").append(innerExtra);
        if (!filter.accountIds().isEmpty()) {
            inner.append(" and t.account_id in (:accountIds)");
        }
        if (!filter.merchantKeys().isEmpty()) {
            inner.append(" and t.merchant_key in (:merchantKeys)");
        }
        inner.append(tagCondition(filter));
        String categoryFilter = filter.categoryKeys().isEmpty() ? "" : " and c.key in (:cats)";
        return " from ("
                + inner
                + ") r join categories c on c.id = r.category_id where true"
                + categoryFilter;
    }

    private static MonthCategoryTotal monthCategory(java.sql.ResultSet rs, int i)
            throws java.sql.SQLException {
        return new MonthCategoryTotal(
                YearMonth.from(rs.getDate("month").toLocalDate()),
                rs.getString("key"),
                CategoryKind.fromDb(rs.getString("kind")),
                rs.getBigDecimal("amount"));
    }

    static JdbcClient.StatementSpec bind(
            JdbcClient.StatementSpec sql,
            UUID householdId,
            ReportRange range,
            ReportFilter filter) {
        sql =
                sql.param("householdId", householdId)
                        .param("from", range.from())
                        .param("to", range.to());
        if (filter.justMe()) {
            sql = sql.param("ownerId", filter.ownerId());
        }
        if (!filter.accountIds().isEmpty()) {
            sql = sql.param("accountIds", filter.accountIds());
        }
        if (!filter.categoryKeys().isEmpty()) {
            sql = sql.param("cats", filter.categoryKeys());
        }
        if (!filter.merchantKeys().isEmpty()) {
            sql = sql.param("merchantKeys", filter.merchantKeys());
        }
        if (!filter.tagIds().isEmpty()) {
            sql = sql.param("tagIds", filter.tagIds());
        }
        return sql;
    }
}
