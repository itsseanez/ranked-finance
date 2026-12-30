package com.rankedfinance.reports;

import com.rankedfinance.categories.PageCursor;
import com.rankedfinance.categories.TransactionRow;
import com.rankedfinance.categories.TransactionRows;
import com.rankedfinance.common.Visibility;
import com.rankedfinance.errors.ApiException;
import com.rankedfinance.reports.ReportTransactionPage.DayTotal;
import java.sql.Date;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * The transactions behind a number on the Reports page. It counts exactly the rows {@link
 * ReportTotals} counts (pending rows, split parents and other-currency accounts are left out).
 * Every query is scoped to the household, and to the view's accounts.
 */
@Repository
public class ReportTransactionsRepository {

    static final int DEFAULT_LIMIT = 50;
    static final int MAX_LIMIT = 100;
    static final int MAX_MERCHANTS = 20;

    /**
     * What a clicked number stands for. Every field is optional and they combine with AND, and with
     * the report's own filter. {@code groupKey} is a category group (all its categories); {@code
     * flow} is {@code income}, {@code spending} (uncategorized included), {@code invested} or
     * {@code cash_flow} (income, spending, and invested).
     */
    public record DrillDown(
            String categoryKey,
            String groupKey,
            String merchantKey,
            YearMonth month,
            String flow) {}

    public record MerchantOption(String merchantKey, String merchant, int count) {}

    private final JdbcClient jdbcClient;

    public ReportTransactionsRepository(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    /** Newest first; {@code cursor} is the previous page's {@code next}, or null. */
    public ReportTransactionPage page(
            UUID householdId,
            UUID viewerId,
            ReportRange range,
            ReportFilter filter,
            DrillDown target,
            String cursorText,
            int limit) {
        flowCondition(target.flow());
        PageCursor cursor = PageCursor.parse("cursor", cursorText);
        int size = limit <= 0 ? DEFAULT_LIMIT : Math.min(limit, MAX_LIMIT);

        Optional<ReportRange> maybeRange = effectiveRange(range, target);
        if (maybeRange.isEmpty()) {
            return new ReportTransactionPage(List.of(), List.of(), null);
        }
        ReportRange effective = maybeRange.get();

        String sql = pageSql(filter, target, cursor.isFirst());
        var spec = bindMatched(jdbcClient.sql(sql), householdId, effective, filter, target);
        spec = spec.param("viewerId", viewerId).param("limit", size + 1);
        if (!cursor.isFirst()) {
            spec =
                    spec.param("beforeDate", Date.valueOf(cursor.date()))
                            .param("beforeId", cursor.id());
        }
        // One row more than asked for, to know whether another page follows.
        List<TransactionRow> rows = spec.query(TransactionRows.ROW_MAPPER).list();
        boolean more = rows.size() > size;
        List<TransactionRow> items = more ? List.copyOf(rows.subList(0, size)) : rows;
        String next = null;
        if (more) {
            TransactionRow last = items.getLast();
            next = new PageCursor(last.date(), last.id()).encode();
        }
        return new ReportTransactionPage(
                items, dayTotals(householdId, effective, filter, target, items), next);
    }

    /** The whole day's signed total for each date in {@code items}, newest first. */
    private List<DayTotal> dayTotals(
            UUID householdId,
            ReportRange effective,
            ReportFilter filter,
            DrillDown target,
            List<TransactionRow> items) {
        if (items.isEmpty()) {
            return List.of();
        }
        // items are newest first, so the last row holds the oldest date and the first the newest.
        LocalDate oldest = items.getLast().date();
        LocalDate newest = items.getFirst().date();
        Set<LocalDate> onPage =
                items.stream().map(TransactionRow::date).collect(Collectors.toSet());
        ReportRange span = new ReportRange(effective.key(), oldest, newest);
        return bindMatched(
                        jdbcClient.sql(dayTotalsSql(filter, target)),
                        householdId,
                        span,
                        filter,
                        target)
                .query(
                        (rs, i) ->
                                new DayTotal(
                                        rs.getObject("date", LocalDate.class),
                                        rs.getBigDecimal("total").setScale(2).toPlainString()))
                .list()
                .stream()
                .filter(d -> onPage.contains(d.date()))
                .toList();
    }

    /** The SQL of one page; a builder so the speed test can explain the query that runs. */
    static String pageSql(ReportFilter filter, DrillDown target, boolean firstPage) {
        // The counted rows are a subquery so their joins don't clash with the row select's; the
        // date bounds repeat on the outside so the (household_id, date) index drives the page.
        return TransactionRows.SELECT
                + " where t.household_id = :householdId and t.date >= :from and t.date <= :to"
                + " and t.id in (select r.id"
                + matchedRows(filter, target)
                + ")"
                + (firstPage ? "" : " and (t.date, t.id) < (:beforeDate, :beforeId)")
                + " order by t.date desc, t.id desc limit :limit";
    }

    /** The SQL of the per-day totals; a builder so the speed test can explain it. */
    static String dayTotalsSql(ReportFilter filter, DrillDown target) {
        return "select r.date, sum(r.amount)::numeric(14,2) as total"
                + matchedRows(filter, target)
                + " group by r.date order by r.date desc";
    }

    /** The report range narrowed to {@code target.month()}, or empty when they don't overlap. */
    private static Optional<ReportRange> effectiveRange(ReportRange range, DrillDown target) {
        LocalDate from = range.from();
        LocalDate to = range.to();
        if (target.month() != null) {
            from = from.isAfter(target.month().atDay(1)) ? from : target.month().atDay(1);
            to = to.isBefore(target.month().atEndOfMonth()) ? to : target.month().atEndOfMonth();
        }
        if (from.isAfter(to)) {
            return Optional.empty();
        }
        return Optional.of(new ReportRange(range.key(), from, to));
    }

    /** Shared counted-rows and narrowing clauses for page, day totals, and summary queries. */
    private static String matchedRows(ReportFilter filter, DrillDown target) {
        String flow = target.flow();
        String inner = "invested".equals(flow) ? ReportTotals.INVESTED_INNER : "";
        String outer = flowCondition(flow);
        if (target.categoryKey() != null) {
            outer += " and c.key = :drillCategory";
        }
        if (target.groupKey() != null) {
            outer += " and c.parent_id = (select id from categories where key = :drillGroup)";
        }
        if (target.merchantKey() != null) {
            outer += " and r.merchant_key = :drillMerchant";
        }
        return ReportTotals.countedRows(filter, inner) + outer;
    }

    private static JdbcClient.StatementSpec bindMatched(
            JdbcClient.StatementSpec spec,
            UUID householdId,
            ReportRange range,
            ReportFilter filter,
            DrillDown target) {
        spec = ReportTotals.bind(spec, householdId, range, filter);
        if (target.categoryKey() != null) {
            spec = spec.param("drillCategory", target.categoryKey());
        }
        if (target.groupKey() != null) {
            spec = spec.param("drillGroup", target.groupKey());
        }
        if (target.merchantKey() != null) {
            spec = spec.param("drillMerchant", target.merchantKey());
        }
        return spec;
    }

    /** Outer SQL condition for a {@code flow} value; rejects unknown flows. */
    private static String flowCondition(String flow) {
        if (flow == null) {
            return "";
        }
        return switch (flow) {
            case "income" -> " and c.kind = 'income'";
            case "spending" -> " and c.kind = 'spending'";
            case "invested" -> " and c.key = 'transfer.investment'" + ReportTotals.INVESTED_OUTER;
            case "cash_flow" ->
                    " and (c.kind in ('income', 'spending') or (c.key = 'transfer.investment'"
                            + ReportTotals.INVESTED_OUTER
                            + "))";
            default ->
                    throw ApiException.invalidField(
                            "flow", "Pick income, spending, invested, or cash_flow.");
        };
    }

    /**
     * Merchants whose key contains {@code q} (case-insensitive), most transactions first. A blank
     * {@code q} lists the top merchants. {@code merchant} is the name on the latest row. The
     * household view searches the shared accounts' rows; Just me ({@code ownerId} set) the rows of
     * the accounts that person owns. Another person's private account is never searched.
     */
    public List<MerchantOption> merchants(UUID householdId, UUID ownerId, String q, int limit) {
        int size = Math.max(1, Math.min(limit, MAX_MERCHANTS));
        boolean search = q != null && !q.isBlank();
        var spec =
                jdbcClient
                        .sql(merchantsSql(search, ownerId != null))
                        .param("householdId", householdId)
                        .param("limit", size);
        if (ownerId != null) {
            spec = spec.param("ownerId", ownerId);
        }
        if (search) {
            spec = spec.param("pattern", "%" + escapeLike(q.strip().toUpperCase()) + "%");
        }
        return spec.query(
                        (rs, i) ->
                                new MerchantOption(
                                        rs.getString("merchant_key"),
                                        rs.getString("merchant"),
                                        rs.getInt("n")))
                .list();
    }

    /** The SQL of the merchant search; a builder so the speed test can explain it. */
    static String merchantsSql(boolean search, boolean justMe) {
        return """
                select t.merchant_key,
                       (array_agg(t.merchant order by t.date desc, t.id desc))[1] as merchant,
                       count(*) as n
                from transactions t
                join accounts a on a.id = t.account_id and a.household_id = t.household_id
                where t.household_id = :householdId and t.merchant_key is not null
                """
                + " and "
                + (justMe ? ReportTotals.OWNED_BY_VIEWER : Visibility.SHARED_ONLY)
                + (search ? " and t.merchant_key like :pattern escape '\\'" : "")
                + " group by t.merchant_key"
                + " order by n desc, t.merchant_key limit :limit";
    }

    /** The text is matched literally: %, _ and the escape character itself lose their meaning. */
    private static String escapeLike(String text) {
        return text.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }
}
