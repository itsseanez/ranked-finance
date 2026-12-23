package com.rankedfinance.categories;

import com.rankedfinance.common.Visibility;
import java.sql.Date;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.SqlArrayValue;
import org.springframework.stereotype.Repository;

/**
 * Reads the rows the Review screens show. Every query is scoped to the household, and reads to what
 * the viewer sees: a private account's transactions are in its owner's Review only.
 */
@Repository
class ReviewRepository {

    private final JdbcClient jdbcClient;

    ReviewRepository(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    int countUncategorized(UUID householdId, UUID viewerId) {
        return jdbcClient
                .sql(
                        """
                        select count(*) from transactions t
                        join accounts a on a.id = t.account_id
                        join categories c on c.id = t.category_id
                        where t.household_id = :householdId and not t.pending and c.key = :key
                          and %s
                        """
                                .formatted(Visibility.VISIBLE_TO_VIEWER))
                .param("householdId", householdId)
                .param("viewerId", viewerId)
                .param("key", Category.UNCATEGORIZED_KEY)
                .query(Integer.class)
                .single();
    }

    /** Outflows with an open suggestion the viewer may answer (both halves visible to them). */
    int countTransfers(UUID householdId, UUID viewerId) {
        return jdbcClient
                .sql(
                        "select count(distinct s.out_transaction_id)"
                                + TransferSuggestionRepository.VISIBLE_SUGGESTIONS
                                + " and s.state = 'open'")
                .param("householdId", householdId)
                .param("viewerId", viewerId)
                .query(Integer.class)
                .single();
    }

    /**
     * Newest first. The before pair is the last row of the previous page, or null for the first
     * page.
     */
    List<TransactionRow> uncategorized(
            UUID householdId, UUID viewerId, LocalDate beforeDate, UUID beforeId, int limit) {
        boolean paged = beforeDate != null;
        var spec =
                jdbcClient
                        .sql(
                                TransactionRows.SELECT
                                        + " where t.household_id = :householdId and not t.pending"
                                        + " and c.key = :key and "
                                        + Visibility.VISIBLE_TO_VIEWER
                                        + (paged
                                                ? " and (t.date, t.id) < (:beforeDate, :beforeId)"
                                                : "")
                                        + " order by t.date desc, t.id desc limit :limit")
                        .param("householdId", householdId)
                        .param("viewerId", viewerId)
                        .param("key", Category.UNCATEGORIZED_KEY)
                        .param("limit", limit);
        if (paged) {
            spec = spec.param("beforeDate", Date.valueOf(beforeDate)).param("beforeId", beforeId);
        }
        return spec.query(TransactionRows.ROW_MAPPER).list();
    }

    /** The rows among these that the viewer sees; the others are simply missing. */
    List<TransactionRow> byIds(UUID householdId, UUID viewerId, Collection<UUID> ids) {
        if (ids.isEmpty()) {
            return List.of();
        }
        return jdbcClient
                .sql(
                        TransactionRows.SELECT
                                + " where t.household_id = :householdId and t.id = any(:ids) and "
                                + Visibility.VISIBLE_TO_VIEWER)
                .param("householdId", householdId)
                .param("viewerId", viewerId)
                .param("ids", new SqlArrayValue("uuid", ids.toArray()))
                .query(TransactionRows.ROW_MAPPER)
                .list();
    }

    /** Empty when the row doesn't exist, or is on a private account the viewer doesn't own. */
    Optional<TransactionRow> find(UUID householdId, UUID viewerId, UUID id) {
        return byIds(householdId, viewerId, List.of(id)).stream().findFirst();
    }

    /** True when the row is money in on a debt account (a payment arriving on a loan or card). */
    boolean isMoneyInOnDebt(UUID householdId, UUID id) {
        return jdbcClient
                .sql(
                        """
                        select exists (
                          select 1 from transactions t
                          join accounts a on a.id = t.account_id and a.household_id = t.household_id
                          where t.household_id = :householdId and t.id = :id
                            and t.amount > 0 and a.kind = 'debt')
                        """)
                .param("householdId", householdId)
                .param("id", id)
                .query(Boolean.class)
                .single();
    }

    void setUserCategory(UUID householdId, UUID id, UUID categoryId) {
        jdbcClient
                .sql(
                        """
                        update transactions
                        set category_id = :categoryId, category_source = 'user',
                            category_confirmed = true
                        where id = :id and household_id = :householdId
                        """)
                .param("categoryId", categoryId)
                .param("id", id)
                .param("householdId", householdId)
                .update();
    }
}
