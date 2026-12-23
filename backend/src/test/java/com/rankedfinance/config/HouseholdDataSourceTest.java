package com.rankedfinance.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.rankedfinance.TestcontainersConfiguration;
import com.rankedfinance.common.HouseholdContext;
import com.zaxxer.hikari.HikariDataSource;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.UUID;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jdbc.test.autoconfigure.JdbcTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * The household setting on pooled connections, against real Postgres (Review Focus 1). The leak
 * tests use a pool of one connection, so "the next borrow" is certainly the same connection.
 */
@JdbcTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@Import(TestcontainersConfiguration.class)
class HouseholdDataSourceTest {

    @Autowired DataSource appDataSource;
    @Autowired PostgreSQLContainer postgres;

    final UUID householdA = UUID.randomUUID();
    HikariDataSource pool;
    DataSource wrapped;

    @BeforeEach
    void onePooledConnection() {
        pool = new HikariDataSource();
        pool.setJdbcUrl(postgres.getJdbcUrl());
        pool.setUsername("rankedfinance_app");
        pool.setPassword("rankedfinance_app");
        pool.setMaximumPoolSize(1);
        wrapped =
                (DataSource)
                        new HouseholdDataSource.Installer()
                                .postProcessAfterInitialization(pool, "dataSource");
    }

    @AfterEach
    void closePool() {
        pool.close();
    }

    @Test
    void connectionCarriesTheCurrentHousehold() {
        // The app's own DataSource bean is the wrapped one, so JdbcClient and transactions see it.
        assertThat(appDataSource).isInstanceOf(HouseholdDataSource.class);
        JdbcClient jdbc = JdbcClient.create(appDataSource);

        assertThat(HouseholdContext.call(householdA, () -> setting(jdbc)))
                .isEqualTo(householdA.toString());

        TransactionTemplate tx =
                new TransactionTemplate(new DataSourceTransactionManager(appDataSource));
        String inTransaction =
                HouseholdContext.call(householdA, () -> tx.execute(s -> setting(jdbc)));
        assertThat(inTransaction).isEqualTo(householdA.toString());

        assertThat(setting(jdbc)).isEmpty();
    }

    @Test
    void settingIsResetWhenTheConnectionReturns() throws SQLException {
        HouseholdContext.run(
                householdA,
                () ->
                        assertThat(setting(JdbcClient.create(wrapped)))
                                .isEqualTo(householdA.toString()));

        // Straight from the pool, past the wrapper: what the next borrower gets before any set.
        try (Connection raw = pool.getConnection()) {
            assertThat(setting(raw)).isNullOrEmpty();
        }
        assertThat(setting(JdbcClient.create(wrapped))).isEmpty();
    }

    @Test
    void settingIsResetEvenWhenTheWorkFailed() throws SQLException {
        assertThatThrownBy(
                        () ->
                                HouseholdContext.run(
                                        householdA,
                                        () ->
                                                new TransactionTemplate(
                                                                new DataSourceTransactionManager(
                                                                        wrapped))
                                                        .executeWithoutResult(
                                                                s -> {
                                                                    JdbcClient.create(wrapped)
                                                                            .sql("select 1/0")
                                                                            .query(Integer.class)
                                                                            .single();
                                                                })))
                .hasMessageContaining("division by zero");

        try (Connection raw = pool.getConnection()) {
            assertThat(setting(raw)).isNullOrEmpty();
        }
    }

    @Test
    void aNestedHouseholdPutsTheOuterOneBack() {
        UUID householdB = UUID.randomUUID();
        JdbcClient jdbc = JdbcClient.create(wrapped);

        HouseholdContext.run(
                householdA,
                () -> {
                    HouseholdContext.run(
                            householdB,
                            () -> assertThat(setting(jdbc)).isEqualTo(householdB.toString()));
                    assertThat(HouseholdContext.current()).contains(householdA);
                    assertThat(setting(jdbc)).isEqualTo(householdA.toString());
                });
        assertThat(HouseholdContext.current()).isEmpty();
    }

    @Test
    void closeWithAutocommitOffStillResetsTheSetting() throws SQLException {
        HouseholdContext.run(
                householdA,
                () -> {
                    try (Connection connection = wrapped.getConnection()) {
                        connection.setAutoCommit(false);
                        assertThat(setting(connection)).isEqualTo(householdA.toString());
                    } catch (SQLException e) {
                        throw new IllegalStateException(e);
                    }
                });

        try (Connection raw = pool.getConnection()) {
            assertThat(setting(raw)).isNullOrEmpty();
        }
    }

    @Test
    void theContextIsGoneAfterTheWork() {
        HouseholdContext.run(
                householdA, () -> assertThat(HouseholdContext.current()).contains(householdA));
        assertThat(HouseholdContext.current()).isEmpty();
    }

    private static String setting(JdbcClient jdbc) {
        return jdbc.sql("select current_setting('app.household_id', true)")
                .query(String.class)
                .single();
    }

    private static String setting(Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement();
                ResultSet rs =
                        statement.executeQuery(
                                "select current_setting('app.household_id', true)")) {
            rs.next();
            return rs.getString(1);
        }
    }
}
