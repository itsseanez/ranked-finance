package com.rankedfinance.households;

import static org.assertj.core.api.Assertions.assertThat;

import com.rankedfinance.TestcontainersConfiguration;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * Runs V40 against a database that stopped at V39 with two households in it, each with two admins
 * and one row in every household table. Each test uses its own throwaway database inside the shared
 * container, so the app's database is untouched.
 */
@SpringJUnitConfig(TestcontainersConfiguration.class)
class HouseholdUserIdsDroppedMigrationTest {

    /** Every household table; V40 drops user_id from each. */
    private static final List<String> HOUSEHOLD_TABLES =
            List.of(
                    "connections",
                    "accounts",
                    "deleted_provider_accounts",
                    "transactions",
                    "balance_snapshots",
                    "monthly_totals",
                    "transfer_suggestions",
                    "category_rules",
                    "plan_settings",
                    "plan_goals",
                    "plan_loan_routes",
                    "rank_days",
                    "rank_state",
                    "rank_history",
                    "saved_reports",
                    "sync_jobs",
                    "merchant_logos");

    @Autowired PostgreSQLContainer postgres;

    // The household's answer is its first admin's: in A the first admin said "I don't own my
    // home"; in B only the admin who joined later did.
    @Test
    void ownsNoHomeMovesToTheHouseholdFromItsFirstAdmin() throws Exception {
        String url = databaseAt39();
        UUID a;
        UUID b;
        UUID category = UUID.randomUUID();
        try (Connection c = owner(url);
                Statement s = c.createStatement()) {
            insertCategory(s, category);
            a = household(s, "a", true, false);
            b = household(s, "b", false, true);
        }

        migrate(url, null);

        try (Connection c = owner(url);
                Statement s = c.createStatement()) {
            assertThat(text(s, "select owns_no_home from households where id = '" + a + "'"))
                    .isEqualTo("t");
            assertThat(text(s, "select owns_no_home from households where id = '" + b + "'"))
                    .isEqualTo("f");
            assertThat(columns(s, "users"))
                    .doesNotContain("owns_no_home", "time_zone", "home_currency");
        }
    }

    @Test
    void householdDataSurvivesWithoutUserIds() throws Exception {
        String url = databaseAt39();
        UUID category = UUID.randomUUID();
        UUID a;
        UUID b;
        try (Connection c = owner(url);
                Statement s = c.createStatement()) {
            insertCategory(s, category);
            s.execute(
                    "insert into category_rules (id, household_id, pattern, match, category_id,"
                            + " priority) values (gen_random_uuid(), null, 'STARTER', 'contains', '"
                            + category
                            + "', 0)");
            a = household(s, "a", false, false);
            b = household(s, "b", false, false);
            seedData(s, a, adminOf(s, a), "item-a", category);
            seedData(s, b, adminOf(s, b), "item-b", category);
        }

        migrate(url, null);

        try (Connection c = owner(url);
                Statement s = c.createStatement()) {
            for (String t : HOUSEHOLD_TABLES) {
                assertThat(columns(s, t)).as(t).doesNotContain("user_id");
                for (UUID h : List.of(a, b)) {
                    assertThat(
                                    count(
                                            s,
                                            "select count(*) from "
                                                    + t
                                                    + " where household_id = '"
                                                    + h
                                                    + "'"))
                            .as(t + " rows in " + h)
                            .isPositive();
                }
            }
            assertThat(count(s, "select count(*) from transactions")).isEqualTo(4);
            assertThat(count(s, "select count(*) from category_rules where household_id is null"))
                    .as("starter rules stay")
                    .isEqualTo(1);
            assertThat(count(s, "select count(*) from accounts where owner_user_id is null"))
                    .isZero();
            assertThat(count(s, "select count(*) from connections where linked_by_user_id is null"))
                    .isZero();
            assertThat(count(s, "select count(*) from counted_accounts")).isEqualTo(2);
            assertThat(
                            text(
                                    s,
                                    "select array_to_string(reloptions, ',') from pg_class"
                                            + " where relname = 'counted_accounts'"))
                    .contains("security_invoker=true");
            assertThat(
                            count(
                                    s,
                                    "select count(*) from pg_proc"
                                            + " where proname = 'fill_household_id_from_user'"))
                    .as("the temporary V35 trigger function is gone")
                    .isZero();
            assertThat(
                            count(
                                    s,
                                    "select count(*) from pg_trigger where tgname = 'fill_household_id'"))
                    .isZero();
        }
    }

    private static void insertCategory(Statement s, UUID category) throws Exception {
        s.execute(
                "insert into categories (id, key, name, kind, position) values ('"
                        + category
                        + "', 'groceries', 'Groceries', 'spending', 0)");
    }

    /**
     * A household with two admins, the first joining a day before the second, each with their own
     * "I don't own my home" answer. Returns the household's id.
     */
    private static UUID household(
            Statement s, String name, boolean firstNoHome, boolean secondNoHome) throws Exception {
        UUID household = UUID.randomUUID();
        s.execute(
                "insert into households (id, name, home_currency) values ('"
                        + household
                        + "', '"
                        + name
                        + "', 'USD')");
        person(s, household, name + "-first@example.com", firstNoHome, "now() - interval '1 day'");
        person(s, household, name + "-second@example.com", secondNoHome, "now()");
        return household;
    }

    private static void person(
            Statement s, UUID household, String email, boolean ownsNoHome, String joinedAt)
            throws Exception {
        UUID user = UUID.randomUUID();
        s.execute(
                "insert into users (id, email, display_name, current_household_id, owns_no_home)"
                        + " values ('"
                        + user
                        + "', '"
                        + email
                        + "', 'Sam', '"
                        + household
                        + "', "
                        + ownsNoHome
                        + ")");
        s.execute(
                "insert into household_members (household_id, user_id, role, joined_at) values ('"
                        + household
                        + "', '"
                        + user
                        + "', 'admin', "
                        + joinedAt
                        + ")");
    }

    private static UUID adminOf(Statement s, UUID household) throws Exception {
        return UUID.fromString(
                text(
                        s,
                        "select user_id from household_members where household_id = '"
                                + household
                                + "' order by joined_at limit 1"));
    }

    /** One row in every household table, written as V39's code wrote them (user_id included). */
    private static void seedData(
            Statement s, UUID household, UUID user, String itemId, UUID category) throws Exception {
        UUID connection = UUID.randomUUID();
        UUID account = UUID.randomUUID();
        UUID out = UUID.randomUUID();
        UUID in = UUID.randomUUID();
        String h = "'" + household + "'";
        String u = "'" + user + "'";
        for (String sql :
                List.of(
                        "insert into connections (id, household_id, linked_by_user_id, provider,"
                                + " external_id, encrypted_credential) values ('"
                                + connection
                                + "', "
                                + h
                                + ", "
                                + u
                                + ", 'plaid', '"
                                + itemId
                                + "', '\\x01'::bytea)",
                        "insert into accounts (id, household_id, user_id, owner_user_id,"
                                + " connection_id, source, name, kind, currency,"
                                + " provider_account_id) values ('"
                                + account
                                + "', "
                                + h
                                + ", "
                                + u
                                + ", "
                                + u
                                + ", '"
                                + connection
                                + "', 'provider', 'Checking', 'cash', 'USD', 'acc-1')",
                        "insert into deleted_provider_accounts (household_id, user_id,"
                                + " connection_id, provider_account_id) values ("
                                + h
                                + ", "
                                + u
                                + ", '"
                                + connection
                                + "', 'gone')",
                        "insert into transactions (id, household_id, user_id, account_id, date,"
                                + " amount, currency, pending, description) values ('"
                                + out
                                + "', "
                                + h
                                + ", "
                                + u
                                + ", '"
                                + account
                                + "', '2026-01-01', 10, 'USD', false, 'Out'), ('"
                                + in
                                + "', "
                                + h
                                + ", "
                                + u
                                + ", '"
                                + account
                                + "', '2026-01-01', -10, 'USD', false, 'In')",
                        "insert into balance_snapshots (account_id, household_id, user_id, date,"
                                + " balance) values ('"
                                + account
                                + "', "
                                + h
                                + ", "
                                + u
                                + ", '2026-01-01', 100)",
                        "insert into monthly_totals (household_id, user_id, month, category_id,"
                                + " amount) values ("
                                + h
                                + ", "
                                + u
                                + ", '2026-01-01', '"
                                + category
                                + "', 10)",
                        "insert into transfer_suggestions (id, household_id, user_id,"
                                + " out_transaction_id, in_transaction_id, state) values"
                                + " (gen_random_uuid(), "
                                + h
                                + ", "
                                + u
                                + ", '"
                                + out
                                + "', '"
                                + in
                                + "', 'open')",
                        "insert into category_rules (id, household_id, user_id, pattern, match,"
                                + " category_id, priority) values (gen_random_uuid(), "
                                + h
                                + ", "
                                + u
                                + ", 'SHOP', 'contains', '"
                                + category
                                + "', 0)",
                        "insert into plan_settings (household_id, user_id) values ("
                                + h
                                + ", "
                                + u
                                + ")",
                        "insert into plan_goals (id, household_id, user_id, name, target_amount,"
                                + " position) values (gen_random_uuid(), "
                                + h
                                + ", "
                                + u
                                + ", 'Trip', 1000, 0)",
                        "insert into plan_loan_routes (household_id, user_id, account_id, route)"
                                + " values ("
                                + h
                                + ", "
                                + u
                                + ", '"
                                + account
                                + "', 'pay_off')",
                        "insert into rank_days (household_id, user_id, date, skipped) values ("
                                + h
                                + ", "
                                + u
                                + ", '2026-01-01', true)",
                        "insert into rank_state (household_id, user_id, rank, since) values ("
                                + h
                                + ", "
                                + u
                                + ", null, '2026-01-01')",
                        "insert into rank_history (id, household_id, user_id, date, rank, kind)"
                                + " values (gen_random_uuid(), "
                                + h
                                + ", "
                                + u
                                + ", '2026-01-01', null, 'started')",
                        "insert into saved_reports (id, household_id, user_id, name, setup) values"
                                + " (gen_random_uuid(), "
                                + h
                                + ", "
                                + u
                                + ", 'Monthly', '{}')",
                        "insert into sync_jobs (id, household_id, user_id, connection_id, state,"
                                + " run_after) values (gen_random_uuid(), "
                                + h
                                + ", "
                                + u
                                + ", '"
                                + connection
                                + "', 'queued', now())",
                        "insert into merchant_logos (id, household_id, user_id, merchant_key,"
                                + " attempted_at) values (gen_random_uuid(), "
                                + h
                                + ", "
                                + u
                                + ", 'shop', now())")) {
            s.execute(sql);
        }
    }

    private static List<String> columns(Statement s, String table) throws Exception {
        try (ResultSet rs =
                s.executeQuery(
                        "select column_name from information_schema.columns"
                                + " where table_schema = current_schema() and table_name = '"
                                + table
                                + "'")) {
            var names = new java.util.ArrayList<String>();
            while (rs.next()) {
                names.add(rs.getString(1));
            }
            return names;
        }
    }

    private static int count(Statement s, String sql) throws Exception {
        try (ResultSet rs = s.executeQuery(sql)) {
            rs.next();
            return rs.getInt(1);
        }
    }

    private static String text(Statement s, String sql) throws Exception {
        try (ResultSet rs = s.executeQuery(sql)) {
            rs.next();
            return rs.getString(1);
        }
    }

    private String databaseAt39() throws Exception {
        String db = "m40_" + UUID.randomUUID().toString().replace("-", "");
        try (Connection admin = owner(urlFor("rankedfinance"));
                Statement s = admin.createStatement()) {
            s.execute("create database " + db);
        }
        String url = urlFor(db);
        migrate(url, "39");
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
