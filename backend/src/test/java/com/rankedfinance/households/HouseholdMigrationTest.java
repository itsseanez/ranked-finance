package com.rankedfinance.households;

import static org.assertj.core.api.Assertions.assertThat;

import com.rankedfinance.TestcontainersConfiguration;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * Runs V34 against a database that stopped at V33 with an owner in it. It uses its own throwaway
 * database inside the shared container, so the app's database is untouched.
 */
@SpringJUnitConfig(TestcontainersConfiguration.class)
class HouseholdMigrationTest {

    @Autowired PostgreSQLContainer postgres;

    @Test
    void migrationGivesTheOwnerAHouseholdAsAdmin() throws Exception {
        String db = "m34_" + UUID.randomUUID().toString().replace("-", "");
        try (Connection admin = connect("rankedfinance");
                Statement s = admin.createStatement()) {
            s.execute("create database " + db);
        }
        String url = postgres.getJdbcUrl().replaceFirst("/[^/?]+(\\?|$)", "/" + db + "$1");
        Flyway.configure()
                .dataSource(url, "rankedfinance", "rankedfinance")
                .placeholders(java.util.Map.of("app_role", "rankedfinance_app"))
                .target("33")
                .load()
                .migrate();
        try (Connection c = DriverManager.getConnection(url, "rankedfinance", "rankedfinance");
                Statement s = c.createStatement()) {
            s.execute(
                    """
                    insert into users (id, email, display_name, time_zone, home_currency)
                    values (gen_random_uuid(), 'o@example.com', 'Sam', 'America/Toronto', 'CAD')
                    """);
        }
        Flyway.configure()
                .dataSource(url, "rankedfinance", "rankedfinance")
                .placeholders(java.util.Map.of("app_role", "rankedfinance_app"))
                .load()
                .migrate();

        try (Connection c = DriverManager.getConnection(url, "rankedfinance", "rankedfinance");
                Statement s = c.createStatement();
                ResultSet rs =
                        s.executeQuery(
                                """
                                select h.name, h.time_zone, h.home_currency, m.role,
                                       u.current_household_id = h.id as current
                                from users u
                                join household_members m on m.user_id = u.id
                                join households h on h.id = m.household_id
                                """)) {
            assertThat(rs.next()).isTrue();
            assertThat(rs.getString("name")).isEqualTo("Sam's household");
            assertThat(rs.getString("time_zone")).isEqualTo("America/Toronto");
            assertThat(rs.getString("home_currency")).isEqualTo("CAD");
            assertThat(rs.getString("role")).isEqualTo("admin");
            assertThat(rs.getBoolean("current")).isTrue();
            assertThat(rs.next()).isFalse();
        }
    }

    private Connection connect(String db) throws Exception {
        String url = postgres.getJdbcUrl().replaceFirst("/[^/?]+(\\?|$)", "/" + db + "$1");
        return DriverManager.getConnection(url, "rankedfinance", "rankedfinance");
    }
}
