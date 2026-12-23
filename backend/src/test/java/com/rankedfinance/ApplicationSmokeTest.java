package com.rankedfinance;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.scheduling.annotation.ScheduledAnnotationBeanPostProcessor;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
class ApplicationSmokeTest {

    @Autowired JdbcClient jdbcClient;
    @Autowired ApplicationContext context;

    @Test
    void contextLoadsAndUsersTableExists() {
        Long count = jdbcClient.sql("select count(*) from users").query(Long.class).single();
        assertThat(count).isEqualTo(0L);
    }

    // V42 (profile photos) ran, and the app's role can read and write it (V4's default grants).
    @Test
    void userPhotosTableExists() {
        Long count = jdbcClient.sql("select count(*) from user_photos").query(Long.class).single();
        assertThat(count).isEqualTo(0L);
    }

    // The app connects as a role that reads and writes rows only; Flyway migrates as the owner.
    @Test
    void appRunsAsTheRestrictedUser() {
        String user = jdbcClient.sql("select current_user").query(String.class).single();
        assertThat(user).isEqualTo("rankedfinance_app");
    }

    @Test
    void appUserCannotChangeTheSchema() {
        // Spring 4.2.1 reports Postgres's "permission denied" (42501) as
        // PermissionDeniedDataAccessException rather than BadSqlGrammarException; either way it's
        // a DataAccessException, and the root cause proves the database refused.
        assertThatThrownBy(() -> jdbcClient.sql("create table x (id int)").update())
                .isInstanceOf(DataAccessException.class)
                .rootCause()
                .hasMessageContaining("permission denied");
    }

    @Test
    void appUserCannotEditMigrationHistory() {
        assertThatThrownBy(() -> jdbcClient.sql("delete from flyway_schema_history").update())
                .isInstanceOf(DataAccessException.class)
                .rootCause()
                .hasMessageContaining("permission denied");
    }

    // Background timers (the snapshot fill, the daily rank, the sync worker) must not run during
    // tests: a timer firing mid-test competed with the 10-year demo seed for minutes and deadlocked
    // the cleanup's TRUNCATE. The bean below exists only when @EnableScheduling is active.
    @Test
    void backgroundTimersAreOffInTests() {
        assertThat(context.getBeanNamesForType(ScheduledAnnotationBeanPostProcessor.class))
                .isEmpty();
    }

    // See TestcontainersConfiguration: an autoanalyze between a test's TRUNCATE and the next
    // 10-year seed made every seed query plan for empty tables (minutes instead of seconds).
    @Test
    void testDatabaseRunsWithoutAutovacuum() {
        assertThat(jdbcClient.sql("show autovacuum").query(String.class).single()).isEqualTo("off");
    }
}
