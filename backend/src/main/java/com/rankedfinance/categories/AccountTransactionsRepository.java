package com.rankedfinance.categories;

import com.rankedfinance.common.Visibility;
import com.rankedfinance.errors.ApiException;
import com.rankedfinance.errors.ErrorCode;
import java.math.BigDecimal;
import java.sql.Date;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Reads one account's transactions for its detail page. Every query is scoped to the household, and
 * the account must be one the viewer sees: someone else's private account is a 404.
 */
@Repository
class AccountTransactionsRepository {

    static final int DEFAULT_LIMIT = 50;
    static final int MAX_LIMIT = 100;

    /**
     * Which tags a page keeps: rows with any of {@code tagIds}, rows with no tag ({@code
     * untagged}), or either when both are set.
     */
    record TagFilter(Set<UUID> tagIds, boolean untagged) {
        static final TagFilter NONE = new TagFilter(Set.of(), false);
    }

    private final JdbcClient jdbcClient;
    private final TagRepository tags;

    AccountTransactionsRepository(JdbcClient jdbcClient, TagRepository tags) {
        this.jdbcClient = jdbcClient;
        this.tags = tags;
    }

    AccountTransactionPage page(
            UUID householdId,
            UUID viewerId,
            UUID accountId,
            String cursorText,
            String q,
            Integer limit) {
        return page(householdId, viewerId, accountId, cursorText, q, TagFilter.NONE, limit);
    }

    AccountTransactionPage page(
            UUID householdId,
            UUID viewerId,
            UUID accountId,
            String cursorText,
            String q,
            TagFilter tagFilter,
            Integer limit) {
        PageCursor cursor = PageCursor.parse("cursor", cursorText);
        int size = limit == null ? DEFAULT_LIMIT : Math.max(1, Math.min(limit, MAX_LIMIT));
        requireAccount(householdId, viewerId, accountId);

        // One row more than asked for, to know whether another page follows.
        List<TransactionRow> rows =
                rows(householdId, viewerId, accountId, cursor, q, tagFilter, size + 1);
        boolean more = rows.size() > size;
        List<TransactionRow> items = tags.attach(householdId, more ? rows.subList(0, size) : rows);
        String next = null;
        if (more) {
            TransactionRow last = items.getLast();
            next = new PageCursor(last.date(), last.id()).encode();
        }
        return new AccountTransactionPage(items, months(householdId, accountId, items), next);
    }

    /**
     * The page that contains one transaction, so the screen can show and highlight it. Pages are
     * the same slices a walk from the newest row would give, so the cursor continues as usual. The
     * row must be on this account, otherwise it is a 404. A split parent isn't listed (its lines
     * are), so its id opens the page with its first line.
     */
    AccountTransactionPage around(
            UUID householdId, UUID viewerId, UUID accountId, UUID requestedId, Integer limit) {
        UUID transactionId = firstLineOrSelf(householdId, accountId, requestedId);
        int size = limit == null ? DEFAULT_LIMIT : Math.max(1, Math.min(limit, MAX_LIMIT));
        requireAccount(householdId, viewerId, accountId);
        // How many listed rows sort before (are newer than) the target; null when it isn't listed.
        Integer newer =
                jdbcClient
                        .sql(
                                """
                                select (select count(*) from transactions o
                                        where o.household_id = :householdId
                                          and o.account_id = :accountId
                                          and not exists (select 1 from transactions c
                                                          where c.parent_transaction_id = o.id)
                                          and (o.date, o.id) > (t.date, t.id))::int
                                from transactions t
                                where t.id = :id and t.household_id = :householdId
                                  and t.account_id = :accountId
                                  and not exists (select 1 from transactions c
                                                  where c.parent_transaction_id = t.id)
                                """)
                        .param("householdId", householdId)
                        .param("accountId", accountId)
                        .param("id", transactionId)
                        .query(Integer.class)
                        .optional()
                        .orElseThrow(
                                () ->
                                        new ApiException(
                                                ErrorCode.NOT_FOUND, "Transaction not found."));
        int start = newer / size * size;
        if (start == 0) {
            return page(householdId, viewerId, accountId, null, null, size);
        }
        // The page starts after the row just before it; its position gives the cursor.
        PageCursor before =
                jdbcClient
                        .sql(
                                """
                                select t.date, t.id from transactions t
                                where t.household_id = :householdId and t.account_id = :accountId
                                  and not exists (select 1 from transactions c
                                                  where c.parent_transaction_id = t.id)
                                order by t.date desc, t.id desc offset :skip limit 1
                                """)
                        .param("householdId", householdId)
                        .param("accountId", accountId)
                        .param("skip", start - 1)
                        .query(
                                (rs, i) ->
                                        new PageCursor(
                                                rs.getObject("date", LocalDate.class),
                                                rs.getObject("id", UUID.class)))
                        .single();
        return page(householdId, viewerId, accountId, before.encode(), null, size);
    }

    /** The newest line of a split purchase (the first the list shows), or the id itself. */
    private UUID firstLineOrSelf(UUID householdId, UUID accountId, UUID id) {
        return jdbcClient
                .sql(
                        """
                        select c.id from transactions c
                        where c.parent_transaction_id = :id and c.household_id = :householdId
                          and c.account_id = :accountId
                        order by c.date desc, c.id desc limit 1
                        """)
                .param("id", id)
                .param("householdId", householdId)
                .param("accountId", accountId)
                .query(UUID.class)
                .optional()
                .orElse(id);
    }

    private void requireAccount(UUID householdId, UUID viewerId, UUID accountId) {
        boolean visible =
                jdbcClient
                        .sql(
                                "select exists (select 1 from accounts a where a.id = :id"
                                        + " and a.household_id = :householdId and "
                                        + Visibility.VISIBLE_TO_VIEWER
                                        + ")")
                        .param("id", accountId)
                        .param("householdId", householdId)
                        .param("viewerId", viewerId)
                        .query(Boolean.class)
                        .single();
        if (!visible) {
            throw new ApiException(ErrorCode.NOT_FOUND, "Account not found.");
        }
    }

    private List<TransactionRow> rows(
            UUID householdId,
            UUID viewerId,
            UUID accountId,
            PageCursor cursor,
            String q,
            TagFilter tagFilter,
            int limit) {
        boolean search = q != null && !q.isBlank();
        // A split parent is hidden; its lines are listed instead. Pending rows are listed.
        var spec =
                jdbcClient
                        .sql(
                                TransactionRows.SELECT
                                        + " where t.household_id = :householdId"
                                        + " and t.account_id = :accountId"
                                        + " and not exists (select 1 from transactions c"
                                        + " where c.parent_transaction_id = t.id)"
                                        + (search
                                                ? " and (t.merchant ilike :pattern escape '\\'"
                                                        + " or t.description ilike :pattern escape '\\')"
                                                : "")
                                        + TagRepository.tagCondition(
                                                !tagFilter.tagIds().isEmpty(), tagFilter.untagged())
                                        + (cursor.isFirst()
                                                ? ""
                                                : " and (t.date, t.id) < (:beforeDate, :beforeId)")
                                        + " order by t.date desc, t.id desc limit :limit")
                        .param("householdId", householdId)
                        .param("viewerId", viewerId)
                        .param("accountId", accountId)
                        .param("limit", limit);
        if (search) {
            spec = spec.param("pattern", "%" + escapeLike(q.strip()) + "%");
        }
        if (!tagFilter.tagIds().isEmpty()) {
            spec = spec.param("tagIds", tagFilter.tagIds());
        }
        if (!cursor.isFirst()) {
            spec =
                    spec.param("beforeDate", Date.valueOf(cursor.date()))
                            .param("beforeId", cursor.id());
        }
        return spec.query(TransactionRows.ROW_MAPPER).list();
    }

    /** The text is matched literally: %, _ and the escape character itself lose their meaning. */
    static String escapeLike(String text) {
        return text.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }

    /**
     * Money in and out for each month on the page, over the whole month and ignoring the search and
     * the tag filter. Pending rows are left out, and so are split lines (their parent counts once).
     */
    private List<MonthFlow> months(UUID householdId, UUID accountId, List<TransactionRow> items) {
        if (items.isEmpty()) {
            return List.of();
        }
        Set<YearMonth> onPage =
                items.stream().map(r -> YearMonth.from(r.date())).collect(Collectors.toSet());
        LocalDate from = onPage.stream().min(YearMonth::compareTo).orElseThrow().atDay(1);
        LocalDate to =
                onPage.stream().max(YearMonth::compareTo).orElseThrow().plusMonths(1).atDay(1);
        // One date range over the (account_id, date) index; months between the ends that the page
        // skips can't exist (the page is contiguous), but are filtered out below anyway.
        return jdbcClient
                .sql(
                        """
                        select to_char(date_trunc('month', t.date), 'YYYY-MM') as month,
                               coalesce(sum(t.amount) filter (where t.amount > 0), 0) as money_in,
                               coalesce(-sum(t.amount) filter (where t.amount < 0), 0) as money_out,
                               count(*) as n
                        from transactions t
                        where t.household_id = :householdId and t.account_id = :accountId
                          and t.date >= :from and t.date < :to
                          and not t.pending and t.parent_transaction_id is null
                        group by 1
                        order by 1 desc
                        """)
                .param("householdId", householdId)
                .param("accountId", accountId)
                .param("from", Date.valueOf(from))
                .param("to", Date.valueOf(to))
                .query(
                        (rs, i) ->
                                new MonthFlow(
                                        rs.getString("month"),
                                        money(rs.getBigDecimal("money_in")),
                                        money(rs.getBigDecimal("money_out")),
                                        rs.getInt("n")))
                .list()
                .stream()
                .filter(m -> onPage.contains(YearMonth.parse(m.month())))
                .toList();
    }

    private static String money(BigDecimal amount) {
        return amount.setScale(2).toPlainString();
    }
}
