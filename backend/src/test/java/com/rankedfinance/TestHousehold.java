package com.rankedfinance;

import com.rankedfinance.common.HouseholdContext;
import java.lang.reflect.Field;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.UUID;
import java.util.function.Supplier;
import org.junit.jupiter.api.extension.AfterEachCallback;
import org.junit.jupiter.api.extension.BeforeEachCallback;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.springframework.jdbc.datasource.ConnectionHolder;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * Puts a test's own database work in a household. Row-level security (V37, ADR 0030) shows the
 * app's role only the current household's rows, so a test that seeds or reads household tables
 * outside a request (a request gets its household from CurrentHouseholdFilter) must say which
 * household it works in, as a background job does.
 *
 * <p>{@link #run} and {@link #call} work in a household for one block, like {@link
 * HouseholdContext#run}; {@link #enter} works in it for the rest of the test. {@link Reset}, which
 * runs after every test (registered for all tests in {@code junit-platform.properties}), leaves it.
 *
 * <p>The household reaches the database two ways. Connections borrowed from now on carry it, as in
 * the app (HouseholdDataSource reads HouseholdContext). But a test transaction ({@code @JdbcTest}
 * rolls each test back) borrowed its one connection before the test started, so the household is
 * also set on that connection directly, and put back afterwards.
 */
public final class TestHousehold {

    private static final String SETTING = "app.household_id";

    private TestHousehold() {}

    /** Runs {@code work} in this household, then puts back whatever was there before. */
    public static void run(UUID household, Runnable work) {
        call(
                household,
                () -> {
                    work.run();
                    return null;
                });
    }

    /** Like {@link #run}, returning the work's result. */
    public static <T> T call(UUID household, Supplier<T> work) {
        return HouseholdContext.call(
                household,
                () -> {
                    String previous = setOnTestTransaction(household.toString());
                    try {
                        return work.get();
                    } finally {
                        setOnTestTransaction(previous);
                    }
                });
    }

    /** Works in this household from here to the end of the test (or the next enter). */
    public static void enter(UUID household) {
        context().set(household);
        setOnTestTransaction(household.toString());
    }

    /** Leaves the household entered with {@link #enter}: from here on the test works in none. */
    public static void leave() {
        context().remove();
        setOnTestTransaction("");
    }

    /** Work that may throw a checked exception, such as a MockMvc request. */
    @FunctionalInterface
    public interface Work<T> {
        T get() throws Exception;
    }

    /**
     * Runs {@code work} with no household, then goes back to the one the test entered. A job or a
     * webhook starts with no household and must set its own; calling it inside the test's household
     * would hide a job that forgot to. Needs a test without a test transaction: a job can't change
     * the household of a connection the test transaction already holds.
     */
    public static <T> T callWithNone(Work<T> work) throws Exception {
        if (TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException(
                    "A job sets its own household on the connections it borrows; run this test"
                            + " without a test transaction (Propagation.NOT_SUPPORTED)");
        }
        UUID entered = context().get();
        leave();
        try {
            return work.get();
        } finally {
            if (entered != null) {
                enter(entered);
            }
        }
    }

    /** Like {@link #callWithNone}, for work with no result that throws no checked exception. */
    public static void runWithNone(Runnable work) {
        try {
            callWithNone(
                    () -> {
                        work.run();
                        return null;
                    });
        } catch (RuntimeException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * HouseholdContext keeps its value private, so the app can only set it for a block; a test that
     * works in one household throughout gets to set it outright. Reflection reads the private field
     * (Java's way of reaching past {@code private}, here only in tests).
     */
    @SuppressWarnings("unchecked")
    private static ThreadLocal<UUID> context() {
        try {
            Field field = HouseholdContext.class.getDeclaredField("CURRENT");
            field.setAccessible(true);
            return (ThreadLocal<UUID>) field.get(null);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("HouseholdContext changed; update TestHousehold", e);
        }
    }

    /**
     * Sets the household on the connection of the transaction this thread is in, if any, and
     * returns the value it had ({@code ""} for none).
     */
    private static String setOnTestTransaction(String household) {
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            return "";
        }
        String previous = "";
        for (Object resource : TransactionSynchronizationManager.getResourceMap().values()) {
            if (resource instanceof ConnectionHolder holder
                    && holder.isSynchronizedWithTransaction()) {
                previous = set(holder.getConnection(), household);
            }
        }
        return previous;
    }

    private static String set(Connection connection, String household) {
        try (PreparedStatement read =
                        connection.prepareStatement(
                                "select current_setting('" + SETTING + "', true)");
                PreparedStatement write =
                        connection.prepareStatement(
                                "select set_config('" + SETTING + "', ?, false)")) {
            String previous;
            try (ResultSet rs = read.executeQuery()) {
                rs.next();
                previous = rs.getString(1);
            }
            write.setString(1, household);
            write.execute();
            return previous == null ? "" : previous;
        } catch (SQLException e) {
            throw new IllegalStateException("could not set the test's household", e);
        }
    }

    /** Leaves the household a test entered, so the next test starts with none. */
    public static final class Reset implements BeforeEachCallback, AfterEachCallback {

        @Override
        public void beforeEach(ExtensionContext context) {
            context().remove();
        }

        @Override
        public void afterEach(ExtensionContext context) {
            context().remove();
        }
    }
}
