package com.rankedfinance.config;

import static org.assertj.core.api.Assertions.assertThat;

import com.rankedfinance.TestcontainersConfiguration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jdbc.test.autoconfigure.JdbcTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * Row-level security applies only to a role that neither owns the tables nor bypasses it (ADR 0015,
 * ADR 0030). With DB_USER set to the migration user, every policy would be skipped silently; the
 * startup check says so in the log.
 */
@JdbcTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@Import(TestcontainersConfiguration.class)
@ExtendWith(OutputCaptureExtension.class)
class RowLevelSecurityCheckTest {

    private static final String BYPASSER = "rls_check_bypasser";

    @Autowired JdbcClient app;
    @Autowired PostgreSQLContainer postgres;

    JdbcClient owner;

    @BeforeEach
    void connectAsTheOwner() {
        owner = as(postgres.getUsername(), postgres.getPassword());
    }

    @AfterEach
    void dropTheBypasser() {
        owner.sql("drop role if exists " + BYPASSER).update();
    }

    private JdbcClient as(String user, String password) {
        return JdbcClient.create(
                new DriverManagerDataSource(postgres.getJdbcUrl(), user, password));
    }

    @Test
    void appliesToTheAppRole(CapturedOutput output) {
        RowLevelSecurityCheck check = new RowLevelSecurityCheck(app);

        assertThat(check.enforced()).isTrue();
        check.warnIfNotEnforced();
        assertThat(output.getAll()).doesNotContain("row-level security");
    }

    @Test
    void doesNotApplyToTheTablesOwner(CapturedOutput output) {
        RowLevelSecurityCheck check = new RowLevelSecurityCheck(owner);

        assertThat(check.enforced()).isFalse();
        check.warnIfNotEnforced();
        assertThat(output.getAll())
                .contains("WARN")
                .contains("Household isolation is not enforced")
                .contains("DB_USER");
    }

    @Test
    void doesNotApplyToARoleThatBypassesIt() {
        owner.sql("create role " + BYPASSER + " login bypassrls password '" + BYPASSER + "'")
                .update();

        assertThat(new RowLevelSecurityCheck(as(BYPASSER, BYPASSER)).enforced()).isFalse();
    }
}
