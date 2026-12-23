package com.rankedfinance.accounts;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.rankedfinance.TestcontainersConfiguration;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Map;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * Runs V41 against a database that stopped at V40 with two accounts owned by different people. The
 * test uses its own throwaway database inside the shared container, so the app's database is
 * untouched.
 */
@SpringJUnitConfig(TestcontainersConfiguration.class)
class AccountAddedByMigrationTest {

    @Autowired PostgreSQLContainer postgres;

    // Nobody recorded who added an account before V41, so the owner is the best answer there is.
    @Test
    void addedByIsBackfilledFromTheOwner() throws Exception {
        String url = databaseAt40();
        UUID household = UUID.randomUUID();
        UUID sam = UUID.randomUUID();
        UUID pat = UUID.randomUUID();
        UUID samsAccount = UUID.randomUUID();
        UUID patsAccount = UUID.randomUUID();
        try (Connection c = owner(url);
                Statement s = c.createStatement()) {
            s.execute(
                    "insert into households (id, name, home_currency) values ('"
                            + household
                            + "', 'Home', 'USD')");
            person(s, household, sam, "sam@example.com");
            person(s, household, pat, "pat@example.com");
            account(s, household, samsAccount, sam);
            account(s, household, patsAccount, pat);
        }

        migrate(url, null);

        try (Connection c = owner(url);
                Statement s = c.createStatement()) {
            assertThat(addedBy(s, samsAccount)).isEqualTo(sam.toString());
            assertThat(addedBy(s, patsAccount)).isEqualTo(pat.toString());
            assertThat(
                            text(
                                    s,
                                    "select is_nullable from information_schema.columns"
                                            + " where table_name = 'accounts'"
                                            + " and column_name = 'added_by_user_id'"))
                    .isEqualTo("NO");
            // The view is "select *": recreated, it shows the new column and still reads under
            // the app role's row-level security.
            assertThat(
                            text(
                                    s,
                                    "select added_by_user_id from counted_accounts where id = '"
                                            + patsAccount
                                            + "'"))
                    .isEqualTo(pat.toString());
            assertThat(
                            text(
                                    s,
                                    "select array_to_string(reloptions, ',') from pg_class"
                                            + " where relname = 'counted_accounts'"))
                    .contains("security_invoker=true");
            assertThatThrownBy(
                            () ->
                                    s.execute(
                                            "update accounts set added_by_user_id = '"
                                                    + UUID.randomUUID()
                                                    + "' where id = '"
                                                    + samsAccount
                                                    + "'"))
                    .as("added_by_user_id names a real person")
                    .isInstanceOf(SQLException.class);
        }
    }

    private static void person(Statement s, UUID household, UUID user, String email)
            throws Exception {
        s.execute(
                "insert into users (id, email, display_name, current_household_id) values ('"
                        + user
                        + "', '"
                        + email
                        + "', 'Sam', '"
                        + household
                        + "')");
        s.execute(
                "insert into household_members (household_id, user_id, role) values ('"
                        + household
                        + "', '"
                        + user
                        + "', 'admin')");
    }

    private static void account(Statement s, UUID household, UUID id, UUID owner) throws Exception {
        s.execute(
                "insert into accounts (id, household_id, owner_user_id, source, name, kind,"
                        + " currency) values ('"
                        + id
                        + "', '"
                        + household
                        + "', '"
                        + owner
                        + "', 'manual', 'Cash', 'cash', 'USD')");
    }

    private static String addedBy(Statement s, UUID account) throws Exception {
        return text(s, "select added_by_user_id from accounts where id = '" + account + "'");
    }

    private static String text(Statement s, String sql) throws Exception {
        try (ResultSet rs = s.executeQuery(sql)) {
            rs.next();
            return rs.getString(1);
        }
    }

    private String databaseAt40() throws Exception {
        String db = "m41_" + UUID.randomUUID().toString().replace("-", "");
        try (Connection admin = owner(urlFor("rankedfinance"));
                Statement s = admin.createStatement()) {
            s.execute("create database " + db);
        }
        String url = urlFor(db);
        migrate(url, "40");
        return url;
    }

    private static void migrate(String url, String target) {
        var config =
                Flyway.configure()
                        .dataSource(url, "rankedfinance", "rankedfinance")
                        .placeholders(Map.of("app_role", "rankedfinance_app"));
        if (target != null) {
            config.target(target);
        }
        config.load().migrate();
    }

    private String urlFor(String db) {
        return postgres.getJdbcUrl().replaceFirst("/[^/?]+(\\?|$)", "/" + db + "$1");
    }

    private static Connection owner(String url) throws Exception {
        return DriverManager.getConnection(url, "rankedfinance", "rankedfinance");
    }
}
