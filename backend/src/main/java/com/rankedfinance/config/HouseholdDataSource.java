package com.rankedfinance.config;

import com.rankedfinance.common.HouseholdContext;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.UUID;
import javax.sql.DataSource;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.jdbc.datasource.DelegatingDataSource;
import org.springframework.stereotype.Component;

/**
 * The app's DataSource, carrying the current household ({@link HouseholdContext}) onto every
 * connection it hands out, as the Postgres setting {@code app.household_id} that row-level security
 * reads (ADR 0030). Borrowing runs {@code set_config('app.household_id', <id or ''>, false)};
 * giving the connection back runs {@code reset app.household_id} first, so a connection a job used
 * for one household never reaches the pool still set to it.
 *
 * <p>The setting is session-level ({@code false} = not just this transaction), because Spring
 * borrows the connection before it opens the transaction. JdbcClient and Spring transactions both
 * borrow through this DataSource, so the setting holds inside transactions too. Every borrow sets
 * the value, with or without a household, so even a connection whose reset failed is overwritten
 * before anyone uses it.
 *
 * <p>It extends Spring's {@code DelegatingDataSource}, a DataSource that passes every call to the
 * one it wraps, so only the two {@code getConnection} methods change. The connection it hands out
 * is a JDK dynamic proxy: an object Java creates at runtime that implements {@code Connection} by
 * sending every method call to one {@code InvocationHandler} (like a JavaScript {@code Proxy} with
 * a single trap), here {@link ResetOnClose}.
 *
 * <p>Flyway is untouched: with {@code spring.flyway.user} set, Boot gives it a separate DataSource
 * as the schema owner, which isn't a bean and isn't wrapped.
 */
public class HouseholdDataSource extends DelegatingDataSource {

    private static final String SET = "select set_config('app.household_id', ?, false)";
    private static final String RESET = "reset app.household_id";

    HouseholdDataSource(DataSource target) {
        super(target);
    }

    /**
     * Wraps the app's DataSource bean. A {@code BeanPostProcessor} is a hook Spring calls on every
     * bean it creates, which may hand back a replacement; here the replacement for the connection
     * pool is the pool wrapped in a HouseholdDataSource, so everything injected with "the
     * DataSource" gets the wrapper.
     */
    @Component
    public static class Installer implements BeanPostProcessor {

        @Override
        public Object postProcessAfterInitialization(Object bean, String beanName) {
            if (bean instanceof DataSource dataSource && !(bean instanceof HouseholdDataSource)) {
                return new HouseholdDataSource(dataSource);
            }
            return bean;
        }
    }

    @Override
    public Connection getConnection() throws SQLException {
        return carryHousehold(obtainTargetDataSource().getConnection());
    }

    @Override
    public Connection getConnection(String username, String password) throws SQLException {
        return carryHousehold(obtainTargetDataSource().getConnection(username, password));
    }

    private static Connection carryHousehold(Connection connection) throws SQLException {
        try (PreparedStatement set = connection.prepareStatement(SET)) {
            set.setString(1, HouseholdContext.current().map(UUID::toString).orElse(""));
            set.execute();
        } catch (SQLException | RuntimeException e) {
            closeQuietly(connection, e);
            throw e;
        }
        return (Connection)
                Proxy.newProxyInstance(
                        HouseholdDataSource.class.getClassLoader(),
                        new Class<?>[] {Connection.class},
                        new ResetOnClose(connection));
    }

    private static void closeQuietly(Connection connection, Exception original) {
        try {
            connection.close();
        } catch (SQLException closeFailure) {
            original.addSuppressed(closeFailure);
        }
    }

    /**
     * Passes every call through to the pooled connection except {@code close()}, which resets the
     * household first. The reset runs whatever the work did; if it fails, the connection is still
     * handed back and the failure is thrown from close (which Spring logs), never in place of the
     * work's own exception, which was already thrown before close ran.
     */
    private static final class ResetOnClose implements InvocationHandler {

        private final Connection target;
        private boolean closed;

        ResetOnClose(Connection target) {
            this.target = target;
        }

        @Override
        public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
            switch (method.getName()) {
                case "close" -> {
                    close();
                    return null;
                }
                case "isClosed" -> {
                    if (closed) {
                        return true;
                    }
                }
                case "equals" -> {
                    return proxy == args[0];
                }
                case "hashCode" -> {
                    return System.identityHashCode(proxy);
                }
                case "unwrap" -> {
                    if (((Class<?>) args[0]).isInstance(proxy)) {
                        return proxy;
                    }
                }
                case "isWrapperFor" -> {
                    if (((Class<?>) args[0]).isInstance(proxy)) {
                        return true;
                    }
                }
                default -> {}
            }
            try {
                return method.invoke(target, args);
            } catch (InvocationTargetException e) {
                throw e.getCause();
            }
        }

        private void close() throws SQLException {
            if (closed) {
                return;
            }
            closed = true;
            try {
                reset();
            } catch (SQLException | RuntimeException e) {
                closeQuietly(target, e);
                throw e;
            }
            target.close();
        }

        /**
         * Outside a transaction the reset commits at once. Inside one (Spring normally ends it
         * before close), the work is rolled back first, as the pool would do anyway, and the reset
         * is committed on its own, so the pool's rollback can't undo it.
         */
        private void reset() throws SQLException {
            if (target.isClosed()) {
                return;
            }
            boolean autoCommit = target.getAutoCommit();
            if (!autoCommit) {
                target.rollback();
            }
            try (Statement statement = target.createStatement()) {
                statement.execute(RESET);
            }
            if (!autoCommit) {
                target.commit();
            }
        }
    }
}
