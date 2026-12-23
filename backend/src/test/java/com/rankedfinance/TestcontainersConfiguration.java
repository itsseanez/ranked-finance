package com.rankedfinance;

import com.rankedfinance.config.HouseholdDataSource;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.DynamicPropertyRegistrar;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;
import org.testcontainers.utility.MountableFile;

// Every test context, slices included, gets the app's household-carrying DataSource (ADR 0030), so
// HouseholdContext reaches the connections tests borrow just as it does in the running app.
@TestConfiguration(proxyBeanMethods = false)
@Import(HouseholdDataSource.Installer.class)
public class TestcontainersConfiguration {

    private static final String OWNER = "rankedfinance";
    private static final String APP_ROLE = "rankedfinance_app";

    // Same roles as compose.yaml: the owner is POSTGRES_USER, and the init scripts run as the owner
    // on first start, before Flyway, to create the app role and (tests only) let it TRUNCATE.
    @Bean
    PostgreSQLContainer postgresContainer() {
        return new PostgreSQLContainer(DockerImageName.parse("postgres:19"))
                .withDatabaseName(OWNER)
                .withUsername(OWNER)
                .withPassword(OWNER)
                // No autovacuum in tests. Every test empties the tables (TestDatabase), and an
                // autoanalyze of an empty table records 0 rows; the next big write in one
                // transaction (the 10-year demo seed) can't refresh that, so every query plans for
                // empty tables and a 10-second seed took 20 minutes. TRUNCATE alone leaves a table
                // "never analyzed", which Postgres estimates from its real size.
                .withCommand("postgres", "-c", "autovacuum=off")
                .withCopyFileToContainer(
                        MountableFile.forHostPath("../db/init/01-app-role.sql"),
                        "/docker-entrypoint-initdb.d/01-app-role.sql")
                .withCopyFileToContainer(
                        MountableFile.forClasspathResource("db/02-test-truncate.sql"),
                        "/docker-entrypoint-initdb.d/02-test-truncate.sql");
    }

    // A DynamicPropertyRegistrar bean adds Spring properties computed at runtime (here, from the
    // started container), like setting process.env before the app reads its config. It replaces
    // @ServiceConnection, which would connect the app as the container's owner.
    @Bean
    DynamicPropertyRegistrar databaseProperties(PostgreSQLContainer postgres) {
        return registry -> {
            registry.add("spring.datasource.url", postgres::getJdbcUrl);
            registry.add("spring.datasource.username", () -> APP_ROLE);
            registry.add("spring.datasource.password", () -> APP_ROLE);
            registry.add("spring.flyway.user", () -> OWNER);
            registry.add("spring.flyway.password", () -> OWNER);
            // app.sync.worker-enabled is false in src/test/resources/config/application.yaml, not
            // here: properties added here arrive too late for @ConditionalOnProperty.
        };
    }
}
