package com.rankedfinance.categories;

import java.sql.Date;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.SqlArrayValue;
import org.springframework.stereotype.Repository;

/** Reads the rows the Review screens show. Every query is scoped to the user. */
@Repository
class ReviewRepository {

    private final JdbcClient jdbcClient;

    ReviewRepository(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    int countUncategorized(UUID userId) {
        return jdbcClient
                .sql(
                        """
                        select count(*) from transactions t
                        join categories c on c.id = t.category_id
                        where t.user_id = :userId and not t.pending and c.key = :key
                        """)
                .param("userId", userId)
                .param("key", Category.UNCATEGORIZED_KEY)
                .query(Integer.class)
                .single();
    }

    int countTransfers(UUID userId) {
        return jdbcClient
                .sql(
                        """
                        select count(distinct out_transaction_id) from transfer_suggestions
                        where user_id = :userId and state = 'open'
                        """)
                .param("userId", userId)
                .query(Integer.class)
                .single();
    }

    /**
     * Newest first. The before pair is the last row of the previous page, or null for the first
     * page.
     */
    List<TransactionRow> uncategorized(
            UUID userId, LocalDate beforeDate, UUID beforeId, int limit) {
        boolean paged = beforeDate != null;
        var spec =
                jdbcClient
                        .sql(
                                TransactionRows.SELECT
                                        + " where t.user_id = :userId and not t.pending and c.key = :key"
                                        + (paged
                                                ? " and (t.date, t.id) < (:beforeDate, :beforeId)"
                                                : "")
                                        + " order by t.date desc, t.id desc limit :limit")
                        .param("userId", userId)
                        .param("key", Category.UNCATEGORIZED_KEY)
                        .param("limit", limit);
        if (paged) {
            spec = spec.param("beforeDate", Date.valueOf(beforeDate)).param("beforeId", beforeId);
        }
        return spec.query(TransactionRows.ROW_MAPPER).list();
    }

    List<TransactionRow> byIds(UUID userId, Collection<UUID> ids) {
        if (ids.isEmpty()) {
            return List.of();
        }
        return jdbcClient
                .sql(TransactionRows.SELECT + " where t.user_id = :userId and t.id = any(:ids)")
                .param("userId", userId)
                .param("ids", new SqlArrayValue("uuid", ids.toArray()))
                .query(TransactionRows.ROW_MAPPER)
                .list();
    }

    Optional<TransactionRow> find(UUID userId, UUID id) {
        return byIds(userId, List.of(id)).stream().findFirst();
    }

    /** True when the row is money in on a debt account (a payment arriving on a loan or card). */
    boolean isMoneyInOnDebt(UUID userId, UUID id) {
        return jdbcClient
                .sql(
                        """
                        select exists (
                          select 1 from transactions t
                          join accounts a on a.id = t.account_id and a.user_id = t.user_id
                          where t.user_id = :userId and t.id = :id
                            and t.amount > 0 and a.kind = 'debt')
                        """)
                .param("userId", userId)
                .param("id", id)
                .query(Boolean.class)
                .single();
    }

    void setUserCategory(UUID userId, UUID id, UUID categoryId) {
        jdbcClient
                .sql(
                        """
                        update transactions
                        set category_id = :categoryId, category_source = 'user',
                            category_confirmed = true
                        where id = :id and user_id = :userId
                        """)
                .param("categoryId", categoryId)
                .param("id", id)
                .param("userId", userId)
                .update();
    }
}
