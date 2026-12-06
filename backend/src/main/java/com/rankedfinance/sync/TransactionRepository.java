package com.rankedfinance.sync;

import java.sql.Date;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Every method takes the user id first and scopes its SQL to it. */
@Repository
public class TransactionRepository {

    private final JdbcClient jdbcClient;

    public TransactionRepository(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    /**
     * Replaying the same provider id updates the row in place, so a re-sync never duplicates. A
     * transaction with no currency is in its account's currency. Returns the row's id and, for an
     * existing row, its date before the update. The category and transfer columns are never written
     * here, so a provider update keeps what the pipeline or the owner set; the categorizer runs
     * afterwards.
     */
    public UpsertedTransaction upsert(UUID userId, UUID accountId, ProviderTransaction t) {
        return jdbcClient
                .sql(
                        """
                        insert into transactions (id, user_id, account_id, provider_transaction_id,
                                                  date, authorized_date, amount, currency, pending,
                                                  description, merchant, provider_category)
                        values (:id, :userId, :accountId, :providerId, :date, :authorizedDate,
                                :amount,
                                coalesce(cast(:currency as text),
                                         (select currency from accounts
                                          where id = :accountId and user_id = :userId)),
                                :pending, :description, :merchant, :category)
                        on conflict (user_id, provider_transaction_id) do update set
                            account_id = excluded.account_id, date = excluded.date,
                            authorized_date = excluded.authorized_date, amount = excluded.amount,
                            currency = excluded.currency, pending = excluded.pending,
                            description = excluded.description, merchant = excluded.merchant,
                            provider_category = excluded.provider_category
                        returning id, old.date as previous_date
                        """)
                .param("id", UUID.randomUUID())
                .param("userId", userId)
                .param("accountId", accountId)
                .param("providerId", t.providerTransactionId())
                .param("date", Date.valueOf(t.date()))
                .param(
                        "authorizedDate",
                        t.authorizedDate() == null ? null : Date.valueOf(t.authorizedDate()))
                .param("amount", t.amount())
                .param("currency", t.currency())
                .param("pending", t.pending())
                .param("description", t.description())
                .param("merchant", t.merchant())
                .param("category", t.providerCategory())
                // Postgres 18+ lets RETURNING read the row before the update through old.*; it is
                // null when the insert went through.
                .query(
                        (rs, rowNum) -> {
                            Date previous = rs.getDate("previous_date");
                            return new UpsertedTransaction(
                                    rs.getObject("id", UUID.class),
                                    previous == null ? null : previous.toLocalDate());
                        })
                .single();
    }

    /** Deletes the rows and returns their dates, so the months they were in can be recomputed. */
    public List<LocalDate> deleteByProviderIds(
            UUID userId, Collection<String> providerTransactionIds) {
        if (providerTransactionIds.isEmpty()) {
            return List.of();
        }
        return jdbcClient
                .sql(
                        """
                        delete from transactions
                        where user_id = :userId and provider_transaction_id in (:ids)
                        returning date
                        """)
                .param("userId", userId)
                .param("ids", providerTransactionIds)
                .query((rs, rowNum) -> rs.getDate("date").toLocalDate())
                .list();
    }

    /**
     * Deletes the user's pending rows dated before the cutoff (a pending transaction that never
     * posted) and returns their dates, so the months they were in can be recomputed.
     *
     * <p>Safe to delete: transfer matching only loads rows that are not pending and not yet paired
     * (TransferService), and confirming a suggestion refuses a pending row, so a pending row is
     * never in a pair or an open suggestion (see TransferServiceTest
     * pendingAndAlreadyPairedRowsAreNotSuggested).
     */
    public List<LocalDate> deletePendingBefore(UUID userId, LocalDate cutoff) {
        return jdbcClient
                .sql(
                        """
                        delete from transactions
                        where user_id = :userId and pending and date < :cutoff
                        returning date
                        """)
                .param("userId", userId)
                .param("cutoff", Date.valueOf(cutoff))
                .query((rs, rowNum) -> rs.getDate("date").toLocalDate())
                .list();
    }

    /**
     * Copies a category the owner set by hand from one row (a pending transaction) to another (the
     * posted row replacing it). Does nothing when the source row's category wasn't set by hand.
     */
    public void carryCategory(UUID userId, String fromProviderId, UUID toId) {
        jdbcClient
                .sql(
                        """
                        update transactions t
                        set category_id = p.category_id, category_source = p.category_source
                        from transactions p
                        where t.user_id = :userId and t.id = :toId
                          and p.user_id = :userId and p.provider_transaction_id = :fromId
                          and p.category_source = 'user'
                        """)
                .param("userId", userId)
                .param("toId", toId)
                .param("fromId", fromProviderId)
                .update();
    }

    public List<StoredTransaction> findByAccount(UUID userId, UUID accountId) {
        return jdbcClient
                .sql(
                        """
                        select id, provider_transaction_id, date, amount, pending
                        from transactions
                        where user_id = :userId and account_id = :accountId
                        order by date desc, id
                        """)
                .param("userId", userId)
                .param("accountId", accountId)
                .query(
                        (rs, rowNum) ->
                                new StoredTransaction(
                                        rs.getObject("id", UUID.class),
                                        rs.getString("provider_transaction_id"),
                                        rs.getDate("date").toLocalDate(),
                                        rs.getBigDecimal("amount"),
                                        rs.getBoolean("pending")))
                .list();
    }
}
