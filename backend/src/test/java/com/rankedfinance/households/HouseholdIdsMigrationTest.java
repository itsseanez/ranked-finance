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
 * Runs V35 against a database that stopped at V34 with two people in it, each with a household and
 * one row in every household table. Each test uses its own throwaway database inside the shared
 * container, so the app's database is untouched.
 */
@SpringJUnitConfig(TestcontainersConfiguration.class)
class HouseholdIdsMigrationTest {

    /** Every table that gets household_id, and the column that names the row's person. */
    private static final Map<String, String> PERSON_COLUMN =
            Map.ofEntries(
                    Map.entry("connections", "linked_by_user_id"),
                    Map.entry("accounts", "user_id"),
                    Map.entry("deleted_provider_accounts", "user_id"),
                    Map.entry("transactions", "user_id"),
                    Map.entry("balance_snapshots", "user_id"),
                    Map.entry("monthly_totals", "user_id"),
                    Map.entry("transfer_suggestions", "user_id"),
                    Map.entry("category_rules", "user_id"),
                    Map.entry("plan_settings", "user_id"),
                    Map.entry("plan_goals", "user_id"),
                    Map.entry("plan_loan_routes", "user_id"),
                    Map.entry("rank_days", "user_id"),
                    Map.entry("rank_state", "user_id"),
                    Map.entry("rank_history", "user_id"),
                    Map.entry("saved_reports", "user_id"),
                    Map.entry("sync_jobs", "user_id"),
                    Map.entry("merchant_logos", "user_id"));

    @Autowired PostgreSQLContainer postgres;

    @Test
    void everyRowGetsItsUsersHousehold() throws Exception {
        String url = databaseAt34();
        UUID category = UUID.randomUUID();
        try (Connection c = owner(url);
                Statement s = c.createStatement()) {
            s.execute(
                    "insert into categories (id, key, name, kind, position) values ('"
                            + category
                            + "', 'groceries', 'Groceries', 'spending', 0)");
            s.execute(
                    "insert into category_rules (id, user_id, pattern, match, category_id, priority)"
                            + " values (gen_random_uuid(), null, 'STARTER', 'contains', '"
                            + category
                            + "', 0)");
            seedPerson(s, "a@example.com", "item-a", category);
            seedPerson(s, "b@example.com", "item-b", category);
        }

        // Stops at V35: V40 drops the user_id columns this test compares against.
        migrate(url, "35");

        try (Connection c = owner(url);
                Statement s = c.createStatement()) {
            for (var table : PERSON_COLUMN.entrySet()) {
                String t = table.getKey();
                String person = table.getValue();
                assertThat(count(s, "select count(distinct " + person + ") from " + t))
                        .as(t + " people with rows")
                        .isEqualTo(2);
                assertThat(
                                count(
                                        s,
                                        "select count(*) from "
                                                + t
                                                + " r join users u on u.id = r."
                                                + person
                                                + " where r.household_id is distinct from"
                                                + " u.current_household_id"))
                        .as(t + " rows in another household")
                        .isZero();
            }
            assertThat(
                            count(
                                    s,
                                    "select count(*) from category_rules"
                                            + " where user_id is null and household_id is null"))
                    .as("starter rules stay household-free")
                    .isEqualTo(1);
            assertThat(
                            count(
                                    s,
                                    "select count(*) from accounts"
                                            + " where owner_user_id = user_id and visibility = 'shared'"))
                    .isEqualTo(2);
        }
    }

    // R1: code not yet moved to household_id still inserts by user; a trigger fills the household.
    @Test
    void insertsWithoutAHouseholdGetTheirUsersHousehold() throws Exception {
        String url = databaseAt34();
        try (Connection c = owner(url);
                Statement s = c.createStatement()) {
            seedHousehold(s, "a@example.com");
        }
        // Stops at V35: V40 drops the trigger.
        migrate(url, "35");

        try (Connection c = owner(url);
                Statement s = c.createStatement()) {
            s.execute(
                    """
                    insert into connections (id, linked_by_user_id, provider, external_id,
                                             encrypted_credential)
                    select gen_random_uuid(), id, 'plaid', 'item-x', '\\x01'::bytea from users
                    """);
            s.execute(
                    """
                    insert into accounts (id, user_id, source, name, kind, currency)
                    select gen_random_uuid(), id, 'manual', 'Cash', 'cash', 'USD' from users
                    """);
            assertThat(
                            count(
                                    s,
                                    """
                                    select count(*) from connections r
                                    join users u on u.id = r.linked_by_user_id
                                    where r.household_id = u.current_household_id
                                    """))
                    .isEqualTo(1);
            assertThat(
                            count(
                                    s,
                                    """
                                    select count(*) from accounts r
                                    join users u on u.id = r.user_id
                                    where r.household_id = u.current_household_id
                                      and r.owner_user_id = u.id and r.visibility = 'shared'
                                    """))
                    .isEqualTo(1);
        }
    }

    // A plain view runs with its owner's rights, and the owner bypasses row-level security.
    @Test
    void countedAccountsIsSecurityInvoker() throws Exception {
        String url = databaseAt34();
        migrate(url, null);
        try (Connection c = owner(url);
                Statement s = c.createStatement();
                ResultSet rs =
                        s.executeQuery(
                                "select reloptions from pg_class where relname = 'counted_accounts'")) {
            assertThat(rs.next()).isTrue();
            assertThat(rs.getString(1)).contains("security_invoker=true");
        }
    }

    private static void seedPerson(Statement s, String email, String itemId, UUID category)
            throws Exception {
        UUID user = seedHousehold(s, email);
        UUID connection = UUID.randomUUID();
        UUID account = UUID.randomUUID();
        UUID out = UUID.randomUUID();
        UUID in = UUID.randomUUID();
        String u = "'" + user + "'";
        for (String sql :
                List.of(
                        "insert into connections (id, user_id, provider, external_id,"
                                + " encrypted_credential) values ('"
                                + connection
                                + "', "
                                + u
                                + ", 'plaid', '"
                                + itemId
                                + "', '\\x01'::bytea)",
                        "insert into accounts (id, user_id, connection_id, source, name, kind,"
                                + " currency, provider_account_id) values ('"
                                + account
                                + "', "
                                + u
                                + ", '"
                                + connection
                                + "', 'provider', 'Checking', 'cash', 'USD', 'acc-1')",
                        "insert into deleted_provider_accounts (user_id, connection_id,"
                                + " provider_account_id) values ("
                                + u
                                + ", '"
                                + connection
                                + "', 'gone')",
                        "insert into transactions (id, user_id, account_id, date, amount, currency,"
                                + " pending, description) values ('"
                                + out
                                + "', "
                                + u
                                + ", '"
                                + account
                                + "', '2026-01-01', 10, 'USD', false, 'Out'), ('"
                                + in
                                + "', "
                                + u
                                + ", '"
                                + account
                                + "', '2026-01-01', -10, 'USD', false, 'In')",
                        "insert into balance_snapshots (account_id, user_id, date, balance) values ('"
                                + account
                                + "', "
                                + u
                                + ", '2026-01-01', 100)",
                        "insert into monthly_totals (user_id, month, category_id, amount) values ("
                                + u
                                + ", '2026-01-01', '"
                                + category
                                + "', 10)",
                        "insert into transfer_suggestions (id, user_id, out_transaction_id,"
                                + " in_transaction_id, state) values (gen_random_uuid(), "
                                + u
                                + ", '"
                                + out
                                + "', '"
                                + in
                                + "', 'open')",
                        "insert into category_rules (id, user_id, pattern, match, category_id,"
                                + " priority) values (gen_random_uuid(), "
                                + u
                                + ", 'SHOP', 'contains', '"
                                + category
                                + "', 0)",
                        "insert into plan_settings (user_id) values (" + u + ")",
                        "insert into plan_goals (id, user_id, name, target_amount, position)"
                                + " values (gen_random_uuid(), "
                                + u
                                + ", 'Trip', 1000, 0)",
                        "insert into plan_loan_routes (user_id, account_id, route) values ("
                                + u
                                + ", '"
                                + account
                                + "', 'pay_off')",
                        "insert into rank_days (user_id, date, skipped) values ("
                                + u
                                + ", '2026-01-01', true)",
                        "insert into rank_state (user_id, rank, since) values ("
                                + u
                                + ", null, '2026-01-01')",
                        "insert into rank_history (id, user_id, date, rank, kind) values"
                                + " (gen_random_uuid(), "
                                + u
                                + ", '2026-01-01', null, 'started')",
                        "insert into saved_reports (id, user_id, name, setup) values"
                                + " (gen_random_uuid(), "
                                + u
                                + ", 'Monthly', '{}')",
                        "insert into sync_jobs (id, user_id, connection_id, state, run_after)"
                                + " values (gen_random_uuid(), "
                                + u
                                + ", '"
                                + connection
                                + "', 'queued', now())",
                        "insert into merchant_logos (id, user_id, merchant_key, attempted_at)"
                                + " values (gen_random_uuid(), "
                                + u
                                + ", 'shop', now())")) {
            s.execute(sql);
        }
    }

    /** A person with a household of their own (admin, and current), as V34 leaves every user. */
    private static UUID seedHousehold(Statement s, String email) throws Exception {
        UUID user = UUID.randomUUID();
        UUID household = UUID.randomUUID();
        s.execute(
                "insert into households (id, name, home_currency) values ('"
                        + household
                        + "', 'Home', 'USD')");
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
        return user;
    }

    private static int count(Statement s, String sql) throws Exception {
        try (ResultSet rs = s.executeQuery(sql)) {
            rs.next();
            return rs.getInt(1);
        }
    }

    private String databaseAt34() throws Exception {
        String db = "m35_" + UUID.randomUUID().toString().replace("-", "");
        try (Connection admin = owner(urlFor("rankedfinance"));
                Statement s = admin.createStatement()) {
            s.execute("create database " + db);
        }
        String url = urlFor(db);
        migrate(url, "34");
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
