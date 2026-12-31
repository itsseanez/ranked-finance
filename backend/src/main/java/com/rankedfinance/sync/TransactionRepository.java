package com.rankedfinance.sync;

import java.sql.Date;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.SqlArrayValue;
import org.springframework.stereotype.Repository;

/** Every method takes the household id first and scopes its SQL to it. */
@Repository
public class TransactionRepository {

    private static final int BATCH_SIZE = 1_000;

    private final JdbcClient jdbcClient;
    // JdbcClient has no batch API; NamedParameterJdbcTemplate.batchUpdate sends many statements in
    // one round trip.
    private final NamedParameterJdbcTemplate batchJdbc;

    public TransactionRepository(JdbcClient jdbcClient, NamedParameterJdbcTemplate batchJdbc) {
        this.jdbcClient = jdbcClient;
        this.batchJdbc = batchJdbc;
    }

    /**
     * Inserts posted rows in batches and returns their new ids, in order. Nothing is published and
     * the category and transfer columns stay empty; the caller runs the pipeline afterwards. A row
     * whose account isn't the household's is skipped, so only the household's accounts get rows.
     */
    public List<UUID> insertBatch(UUID householdId, List<NewTransaction> rows) {
        List<UUID> ids = new ArrayList<>(rows.size());
        List<SqlParameterSource> batch = new ArrayList<>(BATCH_SIZE);
        for (NewTransaction t : rows) {
            UUID id = UUID.randomUUID();
            ids.add(id);
            batch.add(
                    new MapSqlParameterSource()
                            .addValue("id", id)
                            .addValue("householdId", householdId)
                            .addValue("accountId", t.accountId())
                            .addValue("sourceId", t.sourceId())
                            .addValue("date", Date.valueOf(t.date()))
                            .addValue("amount", t.amount())
                            .addValue("currency", t.currency())
                            .addValue("description", t.description())
                            .addValue("merchant", t.merchant()));
            if (batch.size() == BATCH_SIZE) {
                insert(batch);
                batch.clear();
            }
        }
        if (!batch.isEmpty()) {
            insert(batch);
        }
        return ids;
    }

    private void insert(List<SqlParameterSource> batch) {
        batchJdbc.batchUpdate(
                """
                insert into transactions (id, household_id, account_id,
                                          provider_transaction_id, date, amount, currency, pending,
                                          description, merchant)
                select :id, a.household_id, a.id, :sourceId, :date, :amount, :currency,
                       false, :description, :merchant
                from accounts a
                where a.id = :accountId and a.household_id = :householdId
                """,
                batch.toArray(SqlParameterSource[]::new));
    }

    /**
     * Replaying the same provider id updates the row in place, so a re-sync never duplicates. A
     * transaction with no currency is in its account's currency. Returns the row's id and, for an
     * existing row, its date before the update. The category and transfer columns are never written
     * here, so a provider update keeps what the pipeline or the owner set; the categorizer runs
     * afterwards. The provider id is unique within the household, whoever owns the account.
     */
    public UpsertedTransaction upsert(UUID householdId, UUID accountId, ProviderTransaction t) {
        return jdbcClient
                .sql(
                        """
                        insert into transactions (id, household_id, account_id,
                                                  provider_transaction_id, date, authorized_date,
                                                  amount, currency, pending, description,
                                                  merchant, provider_category)
                        select :id, a.household_id, a.id, :providerId, :date,
                               :authorizedDate, :amount, coalesce(cast(:currency as text), a.currency),
                               :pending, :description, :merchant, :category
                        from accounts a
                        where a.id = :accountId and a.household_id = :householdId
                        on conflict (household_id, provider_transaction_id) do update set
                            account_id = excluded.account_id, date = excluded.date,
                            authorized_date = excluded.authorized_date, amount = excluded.amount,
                            currency = excluded.currency, pending = excluded.pending,
                            description = excluded.description, merchant = excluded.merchant,
                            provider_category = excluded.provider_category
                        returning id, old.date as previous_date
                        """)
                .param("id", UUID.randomUUID())
                .param("householdId", householdId)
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
            UUID householdId, Collection<String> providerTransactionIds) {
        if (providerTransactionIds.isEmpty()) {
            return List.of();
        }
        return jdbcClient
                .sql(
                        """
                        delete from transactions
                        where household_id = :householdId and provider_transaction_id = any(:ids)
                        returning date
                        """)
                .param("householdId", householdId)
                // One array parameter, not one per id: a large sync can exceed the driver's
                // 65,535-parameter limit.
                .param("ids", new SqlArrayValue("text", providerTransactionIds.toArray()))
                .query((rs, rowNum) -> rs.getDate("date").toLocalDate())
                .list();
    }

    /**
     * Deletes the household's pending rows dated before the cutoff (a pending transaction that
     * never posted) and returns their dates, so the months they were in can be recomputed.
     *
     * <p>Safe to delete: transfer matching only loads rows that are not pending and not yet paired
     * (TransferService), and confirming a suggestion refuses a pending row, so a pending row is
     * never in a pair or an open suggestion (see TransferServiceTest
     * pendingAndAlreadyPairedRowsAreNotSuggested).
     */
    public List<LocalDate> deletePendingBefore(UUID householdId, LocalDate cutoff) {
        return jdbcClient
                .sql(
                        """
                        delete from transactions
                        where household_id = :householdId and pending and date < :cutoff
                        returning date
                        """)
                .param("householdId", householdId)
                .param("cutoff", Date.valueOf(cutoff))
                .query((rs, rowNum) -> rs.getDate("date").toLocalDate())
                .list();
    }

    /**
     * Copies a category the owner set by hand from one row (a pending transaction) to another (the
     * posted row replacing it). Does nothing when the source row's category wasn't set by hand.
     */
    public void carryCategory(UUID householdId, String fromProviderId, UUID toId) {
        jdbcClient
                .sql(
                        """
                        update transactions t
                        set category_id = p.category_id, category_source = p.category_source
                        from transactions p
                        where t.household_id = :householdId and t.id = :toId
                          and p.household_id = :householdId and p.provider_transaction_id = :fromId
                          and p.category_source = 'user'
                        """)
                .param("householdId", householdId)
                .param("toId", toId)
                .param("fromId", fromProviderId)
                .update();
    }

    /**
     * Copies the tags of one row (a pending transaction) to another (the posted row replacing it),
     * and the tags taken off it by hand, so a rule doesn't add those back.
     */
    public void carryTags(UUID householdId, String fromProviderId, UUID toId) {
        jdbcClient
                .sql(
                        """
                        insert into transaction_tags (transaction_id, tag_id, household_id, source)
                        select :toId, tt.tag_id, tt.household_id, tt.source
                        from transactions p
                        join transaction_tags tt on tt.transaction_id = p.id
                          and tt.household_id = p.household_id
                        where p.household_id = :householdId and p.provider_transaction_id = :fromId
                        on conflict (transaction_id, tag_id) do nothing
                        """)
                .param("householdId", householdId)
                .param("toId", toId)
                .param("fromId", fromProviderId)
                .update();
        jdbcClient
                .sql(
                        """
                        insert into transaction_tag_removals (transaction_id, tag_id, household_id)
                        select :toId, x.tag_id, x.household_id
                        from transactions p
                        join transaction_tag_removals x on x.transaction_id = p.id
                          and x.household_id = p.household_id
                        where p.household_id = :householdId and p.provider_transaction_id = :fromId
                        on conflict (transaction_id, tag_id) do nothing
                        """)
                .param("householdId", householdId)
                .param("toId", toId)
                .param("fromId", fromProviderId)
                .update();
    }

    public List<StoredTransaction> findByAccount(UUID householdId, UUID accountId) {
        return jdbcClient
                .sql(
                        """
                        select id, provider_transaction_id, date, amount, pending
                        from transactions
                        where household_id = :householdId and account_id = :accountId
                        order by date desc, id
                        """)
                .param("householdId", householdId)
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
