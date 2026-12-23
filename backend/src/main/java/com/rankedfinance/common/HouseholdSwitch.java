package com.rankedfinance.common;

import java.util.UUID;
import java.util.function.Supplier;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Works in another household for part of the current transaction: a sync of a connection whose
 * account was moved to another household, an account move recomputing both households' totals.
 *
 * <p>{@link HouseholdContext#run} alone isn't enough inside a transaction: the transaction borrowed
 * its one database connection when it began, and HouseholdDataSource copied the household onto it
 * then. So this also sets the connection's {@code app.household_id} (the setting row-level security
 * reads) for the block, with {@code set_config(..., true)}: "local", which Postgres undoes by
 * itself when the transaction ends, so the switch can never outlive the transaction, even when the
 * block throws.
 *
 * <p>Already in that household, it just runs the block, with no round trip: the connection's
 * setting always matches HouseholdContext, since only this class changes one inside a transaction.
 */
@Component
public class HouseholdSwitch {

    private static final String SET = "select set_config('app.household_id', :value, true)";

    private final JdbcClient jdbcClient;

    public HouseholdSwitch(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    /** Runs {@code work} in this household, then goes back to the one before. */
    public void run(UUID householdId, Runnable work) {
        call(
                householdId,
                () -> {
                    work.run();
                    return null;
                });
    }

    /**
     * Like {@link #run}, returning the work's result. Only inside a transaction: outside one, each
     * statement borrows a fresh connection, which HouseholdContext alone already handles.
     */
    public <T> T call(UUID householdId, Supplier<T> work) {
        if (householdId == null) {
            throw new IllegalArgumentException("householdId is required");
        }
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("HouseholdSwitch needs an open transaction");
        }
        UUID previous = HouseholdContext.current().orElse(null);
        if (householdId.equals(previous)) {
            return work.get();
        }
        set(householdId.toString());
        T result;
        try {
            result = HouseholdContext.call(householdId, work);
        } catch (RuntimeException e) {
            // The transaction may be aborted, so putting the setting back can fail too; the
            // rollback undoes the local setting anyway. Never hide the work's own exception.
            try {
                set(previous == null ? "" : previous.toString());
            } catch (RuntimeException restoreFailure) {
                e.addSuppressed(restoreFailure);
            }
            throw e;
        }
        set(previous == null ? "" : previous.toString());
        return result;
    }

    private void set(String value) {
        jdbcClient.sql(SET).param("value", value).query(String.class).single();
    }
}
