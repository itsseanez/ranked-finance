package com.rankedfinance.categories;

import com.rankedfinance.categories.TransactionSearchResult.TransactionHit;
import com.rankedfinance.common.Visibility;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Finds purchases by merchant, description, or category name for the command bar. Scoped to the
 * household and to the accounts the viewer sees (shared ones plus their own private ones); hidden,
 * closed, and pending rows are included, and a split purchase appears once, as the purchase. It
 * reads {@code counted_accounts}, not {@code accounts}, so a purchase on a possible-duplicate
 * account (one waiting for the same-account question) doesn't appear twice.
 */
@Repository
class TransactionSearchRepository {

    static final int MIN_QUERY_LENGTH = 2;
    static final int DEFAULT_LIMIT = 8;
    static final int MAX_LIMIT = 20;

    private static final String SQL =
            """
            select t.id, t.account_id, a.name as account_name, a.mask, t.date,
                   t.merchant, t.merchant_key, t.description, c.name as category_name,
                   t.amount, t.currency, t.pending,
                   -- The row the account page lists: a split purchase's newest line on this
                   -- account (the parent itself isn't listed), otherwise the purchase.
                   coalesce((select l.id from transactions l
                             where l.parent_transaction_id = t.id
                               and l.household_id = :householdId
                               and l.account_id = t.account_id
                             order by l.date desc, l.id desc limit 1), t.id) as open_id
            from transactions t
            join counted_accounts a on a.id = t.account_id
            left join categories c on c.id = t.category_id
            where t.household_id = :householdId
              and a.household_id = :householdId
              and t.parent_transaction_id is null
              and (lower(t.merchant) like lower(:pattern) escape '\\'
                   or lower(t.description) like lower(:pattern) escape '\\'
                   or lower(c.name) like lower(:pattern) escape '\\')
              and"""
                    + " "
                    + Visibility.VISIBLE_TO_VIEWER
                    + " order by t.date desc, t.id desc limit :limit";

    private final JdbcClient jdbcClient;

    TransactionSearchRepository(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    TransactionSearchResult search(UUID householdId, UUID viewerId, String q, Integer limit) {
        String text = q == null ? "" : q.strip();
        if (text.length() < MIN_QUERY_LENGTH) {
            return TransactionSearchResult.empty();
        }
        int size = limit == null ? DEFAULT_LIMIT : Math.max(1, Math.min(limit, MAX_LIMIT));
        List<Row> rows =
                jdbcClient
                        .sql(SQL)
                        .param("householdId", householdId)
                        .param("viewerId", viewerId)
                        .param(
                                "pattern",
                                "%" + AccountTransactionsRepository.escapeLike(text) + "%")
                        .param("limit", size)
                        .query(
                                (rs, i) -> {
                                    String merchant = rs.getString("merchant");
                                    String description = rs.getString("description");
                                    String stored = rs.getString("merchant_key");
                                    return new Row(
                                            new TransactionHit(
                                                    rs.getObject("id", UUID.class),
                                                    rs.getObject("account_id", UUID.class),
                                                    rs.getString("account_name"),
                                                    rs.getString("mask"),
                                                    rs.getObject("date", LocalDate.class),
                                                    merchant,
                                                    description,
                                                    rs.getString("category_name"),
                                                    rs.getBigDecimal("amount").toPlainString(),
                                                    rs.getString("currency"),
                                                    rs.getBoolean("pending"),
                                                    rs.getObject("open_id", UUID.class)),
                                            // Rows saved before the column existed have no key yet.
                                            stored != null
                                                    ? stored
                                                    : MerchantKey.of(merchant, description));
                                })
                        .list();
        return result(rows, text);
    }

    private record Row(TransactionHit hit, String key) {}

    private static TransactionSearchResult result(List<Row> rows, String text) {
        List<TransactionHit> hits = new ArrayList<>();
        Set<String> keys = new java.util.LinkedHashSet<>();
        for (Row row : rows) {
            hits.add(row.hit());
            keys.add(row.key());
        }
        Row chosen = null;
        if (keys.size() == 1 && !rows.isEmpty()) {
            chosen = rows.getFirst();
        } else {
            for (Row row : rows) {
                String name = row.hit().merchantName();
                if (name != null && name.strip().equalsIgnoreCase(text)) {
                    chosen = row;
                    break;
                }
            }
        }
        if (chosen == null || chosen.key().isEmpty()) {
            return new TransactionSearchResult(List.copyOf(hits), null, null);
        }
        String name = chosen.hit().merchantName();
        return new TransactionSearchResult(
                List.copyOf(hits),
                chosen.key(),
                name != null && !name.isBlank() ? name : chosen.hit().description());
    }
}
