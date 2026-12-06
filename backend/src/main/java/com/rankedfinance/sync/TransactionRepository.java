package com.rankedfinance.sync;

import java.sql.Date;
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
     * transaction with no currency is in its account's currency.
     */
    public void upsert(UUID userId, UUID accountId, ProviderTransaction t) {
        jdbcClient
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
                .update();
    }

    public int deleteByProviderIds(UUID userId, Collection<String> providerTransactionIds) {
        if (providerTransactionIds.isEmpty()) {
            return 0;
        }
        return jdbcClient
                .sql(
                        """
                        delete from transactions
                        where user_id = :userId and provider_transaction_id in (:ids)
                        """)
                .param("userId", userId)
                .param("ids", providerTransactionIds)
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
