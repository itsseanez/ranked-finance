package com.rankedfinance.categories;

import com.rankedfinance.common.HouseholdContext;
import com.rankedfinance.common.HouseholdWriteLock;
import com.rankedfinance.user.HouseholdRepository;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Fills {@code transactions.merchant_key} for rows saved before the column existed. Runs at
 * startup, after {@link StarterData} (0) and {@link CategoryBackfill} (1), one household at a time
 * (with {@link HouseholdContext} set to it) in batches of 5,000, each batch in its own transaction
 * that takes the household's write lock first. New rows get their key from {@link
 * CategorizationService}.
 */
@Component
public class MerchantKeyBackfill {

    private static final Logger log = LoggerFactory.getLogger(MerchantKeyBackfill.class);

    static final int BATCH_SIZE = 5_000;

    private record Pending(UUID id, String key) {}

    private final JdbcClient jdbcClient;
    private final NamedParameterJdbcTemplate batchJdbc;
    private final HouseholdWriteLock writeLock;
    private final HouseholdRepository households;
    // Like a Node transaction callback wrapper: runs the lambda between BEGIN and COMMIT.
    private final TransactionTemplate transaction;

    public MerchantKeyBackfill(
            JdbcClient jdbcClient,
            NamedParameterJdbcTemplate batchJdbc,
            HouseholdWriteLock writeLock,
            HouseholdRepository households,
            PlatformTransactionManager transactionManager) {
        this.jdbcClient = jdbcClient;
        this.batchJdbc = batchJdbc;
        this.writeLock = writeLock;
        this.households = households;
        this.transaction = new TransactionTemplate(transactionManager);
    }

    @EventListener(ApplicationReadyEvent.class)
    @Order(2)
    void runOnStartup() {
        try {
            run();
        } catch (RuntimeException e) {
            // A fixed message: startup continues, and nothing from the failure is echoed.
            log.error("Could not fill the merchant keys.");
        }
    }

    public void run() {
        for (UUID householdId : households.allIds()) {
            HouseholdContext.run(
                    householdId,
                    () -> {
                        while (Boolean.TRUE.equals(
                                transaction.execute(status -> fillBatch(householdId)))) {
                            // One batch per transaction, until none is left.
                        }
                    });
        }
    }

    /** Fills up to one batch for the household; true when it filled any, so more may remain. */
    private boolean fillBatch(UUID householdId) {
        writeLock.lock(householdId);
        List<Pending> batch =
                jdbcClient
                        .sql(
                                """
                                select id, merchant, description from transactions
                                where household_id = :householdId and merchant_key is null
                                limit :limit
                                """)
                        .param("householdId", householdId)
                        .param("limit", BATCH_SIZE)
                        .query(
                                (rs, rowNum) ->
                                        new Pending(
                                                rs.getObject("id", UUID.class),
                                                MerchantKey.of(
                                                        rs.getString("merchant"),
                                                        rs.getString("description"))))
                        .list();
        if (batch.isEmpty()) {
            return false;
        }
        SqlParameterSource[] updates =
                batch.stream()
                        .map(
                                p ->
                                        new MapSqlParameterSource()
                                                .addValue("householdId", householdId)
                                                .addValue("id", p.id())
                                                .addValue("key", p.key()))
                        .toArray(SqlParameterSource[]::new);
        batchJdbc.batchUpdate(
                "update transactions set merchant_key = :key"
                        + " where household_id = :householdId and id = :id",
                updates);
        return true;
    }
}
