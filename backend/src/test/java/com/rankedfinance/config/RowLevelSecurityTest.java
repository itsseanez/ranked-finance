package com.rankedfinance.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.rankedfinance.TestDatabase;
import com.rankedfinance.TestcontainersConfiguration;
import com.rankedfinance.common.HouseholdContext;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jdbc.test.autoconfigure.JdbcTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * Row-level security (V37, ADR 0030): the database's own check that the app sees only the current
 * household's rows, a second guard behind every query's {@code where household_id = ?}.
 *
 * <p>{@code app} connects as the app's role ({@code rankedfinance_app}), which the policies apply
 * to; {@code owner} connects as the schema owner, which migrations use and which bypasses them. The
 * rows are seeded as the owner, so seeding doesn't depend on what is being tested. No test
 * transaction: each statement borrows its own connection, which carries {@link HouseholdContext}.
 */
@JdbcTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@Import(TestcontainersConfiguration.class)
class RowLevelSecurityTest {

    /** Every household table (V35, and later ones). */
    static final List<String> POLICY_TABLES =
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
                    "merchant_logos",
                    "invitations",
                    "tags",
                    "transaction_tags",
                    "transaction_tag_removals",
                    "category_rule_tags",
                    "income_sources",
                    "income_source_dismissals");

    @Autowired JdbcClient app;
    @Autowired PostgreSQLContainer postgres;

    JdbcClient owner;
    UUID category;
    final UUID a = UUID.randomUUID();
    final UUID b = UUID.randomUUID();

    @BeforeEach
    void seedTwoHouseholdsAsTheOwner() {
        owner =
                JdbcClient.create(
                        new DriverManagerDataSource(
                                postgres.getJdbcUrl(),
                                postgres.getUsername(),
                                postgres.getPassword()));
        category = UUID.randomUUID();
        owner.sql(
                        "insert into categories (id, key, name, kind, position)"
                                + " values (:id, 'rls-test', 'RLS test', 'spending', 999)")
                .param("id", category)
                .update();
        seedHousehold(a, "a@example.com");
        seedHousehold(b, "b@example.com");
    }

    @AfterEach
    void clean() {
        TestDatabase.deleteAllRows(app);
    }

    @Test
    void theAppRunsAsItsOwnRole() {
        // The policies apply to this role only because it doesn't own the tables (ADR 0015).
        assertThat(app.sql("select current_user").query(String.class).single())
                .isEqualTo("rankedfinance_app");
    }

    @Test
    void everyTableWithAHouseholdHasThePolicy() {
        // A household table added later can't be forgotten: any table with household_id needs
        // row-level security and the household_only policy. The one exception is
        // household_members, which CurrentHouseholdFilter reads before any household is set.
        List<String> tables =
                owner.sql(
                                """
                                select c.relname from pg_class c
                                join pg_namespace n on n.oid = c.relnamespace
                                join pg_attribute a on a.attrelid = c.oid
                                where n.nspname = 'public' and c.relkind = 'r'
                                  and a.attname = 'household_id' and not a.attisdropped
                                  and c.relname <> 'household_members'
                                order by c.relname
                                """)
                        .query(String.class)
                        .list();
        assertThat(tables).containsExactlyInAnyOrderElementsOf(POLICY_TABLES);
        for (String table : tables) {
            assertThat(
                            owner.sql(
                                            """
                                            select c.relrowsecurity and exists (
                                              select 1 from pg_policies p
                                              where p.schemaname = 'public'
                                                and p.tablename = c.relname
                                                and p.policyname = 'household_only'
                                                and p.cmd = 'ALL')
                                            from pg_class c where c.oid = :table::regclass
                                            """)
                                    .param("table", table)
                                    .query(Boolean.class)
                                    .single())
                    .as(table)
                    .isTrue();
        }
    }

    @Test
    void noHouseholdSetSeesNoRows() {
        assertThat(HouseholdContext.current()).isEmpty();
        for (String table : POLICY_TABLES) {
            assertThat(householdRows(owner, table)).as("owner sees %s", table).isEqualTo(2);
            assertThat(householdRows(app, table)).as("app sees %s", table).isZero();
        }
    }

    @Test
    void householdASeesNoRowsOfB() {
        HouseholdContext.run(
                a,
                () -> {
                    for (String table : POLICY_TABLES) {
                        assertThat(householdRows(app, table)).as(table).isEqualTo(1);
                        assertThat(rowsOf(app, table, b)).as(table).isZero();
                        assertThat(rowsOf(app, table, a)).as(table).isPositive();
                    }
                    // Writes can't reach B's rows either.
                    assertThat(app.sql("update plan_goals set name = 'Taken'").update())
                            .isEqualTo(1);
                    assertThat(app.sql("delete from saved_reports").update()).isEqualTo(1);
                });
        assertThat(
                        owner.sql("select name from plan_goals where household_id = :b")
                                .param("b", b)
                                .query(String.class)
                                .single())
                .isEqualTo("Trip");
        assertThat(rowsOf(owner, "saved_reports", b)).isEqualTo(1);
    }

    @Test
    void insertIntoAnotherHouseholdIsRejected() {
        HouseholdContext.run(
                a,
                () -> {
                    assertThatThrownBy(
                                    () ->
                                            app.sql(
                                                            "insert into plan_goals (id, household_id, name, target_amount, position)"
                                                                    + " values (:id, :b, 'Sneaky', 1, 1)")
                                                    .param("id", UUID.randomUUID())
                                                    .param("b", b)
                                                    .update())
                            .hasMessageContaining("row-level security");
                    // Moving one of A's rows to B is the same thing.
                    assertThatThrownBy(
                                    () ->
                                            app.sql("update saved_reports set household_id = :b")
                                                    .param("b", b)
                                                    .update())
                            .hasMessageContaining("row-level security");
                });
        // With no household, nothing can be written at all.
        assertThatThrownBy(
                        () ->
                                app.sql(
                                                "insert into plan_goals (id, household_id, name, target_amount, position)"
                                                        + " values (:id, :a, 'Nowhere', 1, 1)")
                                        .param("id", UUID.randomUUID())
                                        .param("a", a)
                                        .update())
                .hasMessageContaining("row-level security");
    }

    @Test
    void starterRulesAreVisibleToEveryHousehold() {
        owner.sql(
                        "insert into category_rules (id, household_id, pattern, match, category_id, priority)"
                                + " values (:id, null, 'RLS STARTER', 'contains', :category, 0)")
                .param("id", UUID.randomUUID())
                .param("category", category)
                .update();

        for (UUID household : List.of(a, b)) {
            HouseholdContext.run(
                    household,
                    () -> {
                        assertThat(starterRules()).isEqualTo(1);
                        // Readable, never writable: the app can't add, change, or remove one.
                        assertThatThrownBy(
                                        () ->
                                                app.sql(
                                                                "insert into category_rules (id, household_id, pattern, match, category_id, priority)"
                                                                        + " values (:id, null, 'MINE', 'contains', :category, 0)")
                                                        .param("id", UUID.randomUUID())
                                                        .param("category", category)
                                                        .update())
                                .hasMessageContaining("row-level security");
                        assertThat(
                                        app.sql(
                                                        "update category_rules set priority = 5"
                                                                + " where household_id is null")
                                                .update())
                                .isZero();
                        assertThat(
                                        app.sql(
                                                        "delete from category_rules"
                                                                + " where household_id is null")
                                                .update())
                                .isZero();
                    });
        }
        assertThat(
                        owner.sql(
                                        "select count(*) from category_rules where household_id is null"
                                                + " and pattern = 'RLS STARTER' and priority = 0")
                                .query(Integer.class)
                                .single())
                .isEqualTo(1);
    }

    @Test
    void onlyTheStarterRuleLoaderWritesStarterRules() {
        // StarterData's way past the policy: a definer function, pinned to public, that the app's
        // role may run and nobody else.
        var row =
                owner.sql(
                                """
                                select p.prosecdef, array_to_string(p.proconfig, ',') as config,
                                       has_function_privilege('rankedfinance_app', p.oid,
                                                              'execute') as app,
                                       has_function_privilege('public', p.oid, 'execute')
                                         as everyone
                                from pg_proc p where p.proname = 'replace_starter_rules'
                                """)
                        .query()
                        .singleRow();
        assertThat(row.get("prosecdef")).isEqualTo(true);
        assertThat(row.get("config")).isEqualTo("search_path=public, pg_temp");
        assertThat(row.get("app")).isEqualTo(true);
        assertThat(row.get("everyone")).isEqualTo(false);

        // It swaps the whole starter set and touches no household's rules.
        app.sql("select replace_starter_rules(cast(:rules as jsonb))")
                .param("rules", "[{\"pattern\": \"RLS NEW\", \"category\": \"rls-test\"}]")
                .query((rs, n) -> 0)
                .list();
        assertThat(
                        owner.sql(
                                        "select pattern from category_rules"
                                                + " where household_id is null")
                                .query(String.class)
                                .list())
                .containsExactly("RLS NEW");
        assertThat(householdRows(owner, "category_rules")).isEqualTo(2);
    }

    @Test
    void ownerRoleBypassesForMigrations() {
        for (String table : POLICY_TABLES) {
            assertThat(householdRows(owner, table)).as(table).isEqualTo(2);
            // Enabled, and not forced: forcing would apply the policy to the owner too.
            assertThat(
                            owner.sql(
                                            "select relrowsecurity and not relforcerowsecurity"
                                                    + " from pg_class where oid = :table::regclass")
                                    .param("table", table)
                                    .query(Boolean.class)
                                    .single())
                    .as(table)
                    .isTrue();
        }
        assertThat(owner.sql("update plan_goals set name = 'Backfilled'").update()).isEqualTo(2);
    }

    private int starterRules() {
        return app.sql(
                        "select count(*) from category_rules where household_id is null"
                                + " and pattern = 'RLS STARTER'")
                .query(Integer.class)
                .single();
    }

    /** How many households have rows in the table. */
    private static int householdRows(JdbcClient jdbc, String table) {
        // Table names can't be bind parameters; these come from the fixed list above.
        return jdbc.sql("select count(distinct household_id) from " + table)
                .query(Integer.class)
                .single();
    }

    private static int rowsOf(JdbcClient jdbc, String table, UUID household) {
        return jdbc.sql("select count(*) from " + table + " where household_id = :h")
                .param("h", household)
                .query(Integer.class)
                .single();
    }

    /** One row in every household table, for a household with one admin. */
    private void seedHousehold(UUID h, String email) {
        UUID person = UUID.randomUUID();
        UUID connection = UUID.randomUUID();
        UUID account = UUID.randomUUID();
        UUID out = UUID.randomUUID();
        UUID in = UUID.randomUUID();
        UUID rule = UUID.randomUUID();
        UUID tag = UUID.randomUUID();
        owner.sql(
                        """
                        insert into households (id, name, home_currency) values (:h, 'H', 'USD');
                        insert into users (id, email, display_name, current_household_id)
                          values (:person, :email, 'P', :h);
                        insert into household_members (household_id, user_id, role)
                          values (:h, :person, 'admin');
                        insert into connections
                            (id, household_id, linked_by_user_id, provider, encrypted_credential)
                          values (:connection, :h, :person, 'plaid', '\\x01');
                        insert into accounts
                            (id, household_id, owner_user_id, added_by_user_id, source, name,
                             kind, currency)
                          values (:account, :h, :person, :person, 'manual', 'Checking', 'cash',
                                  'USD');
                        insert into deleted_provider_accounts
                            (household_id, connection_id, provider_account_id)
                          values (:h, :connection, 'gone');
                        insert into transactions
                            (id, household_id, account_id, date, amount, currency, pending,
                             description)
                          values (:out, :h, :account, '2026-12-01', -5, 'USD', false, 'Out'),
                                 (:in, :h, :account, '2026-12-01', 5, 'USD', false, 'In');
                        insert into balance_snapshots (household_id, account_id, date, balance)
                          values (:h, :account, '2026-12-01', 100);
                        insert into monthly_totals (household_id, month, category_id, amount)
                          values (:h, '2026-12-01', :category, 5);
                        insert into transfer_suggestions
                            (id, household_id, out_transaction_id, in_transaction_id, state)
                          values (gen_random_uuid(), :h, :out, :in, 'open');
                        insert into category_rules
                            (id, household_id, pattern, match, category_id, priority)
                          values (:rule, :h, 'COFFEE', 'contains', :category, 0);
                        insert into tags (id, household_id, name, color)
                          values (:tag, :h, 'Trip', 'sky');
                        insert into transaction_tags (transaction_id, tag_id, household_id, source)
                          values (:out, :tag, :h, 'user');
                        insert into transaction_tag_removals (transaction_id, tag_id, household_id)
                          values (:in, :tag, :h);
                        insert into category_rule_tags (rule_id, tag_id, household_id)
                          values (:rule, :tag, :h);
                        insert into plan_settings (household_id) values (:h);
                        insert into plan_goals (id, household_id, name, target_amount, position)
                          values (gen_random_uuid(), :h, 'Trip', 100, 0);
                        insert into plan_loan_routes (household_id, account_id, route)
                          values (:h, :account, 'pay_off');
                        insert into income_sources
                            (id, household_id, name, type, schedule, planned_amount)
                          values (gen_random_uuid(), :h, 'Pay', 'salary', 'biweekly', 100);
                        insert into income_source_dismissals (household_id, match_key)
                          values (:h, 'account:PAY');
                        insert into rank_days (household_id, date, skipped)
                          values (:h, '2026-12-01', true);
                        insert into rank_state (household_id, since) values (:h, '2026-12-01');
                        insert into rank_history (id, household_id, date, kind)
                          values (gen_random_uuid(), :h, '2026-12-01', 'started');
                        insert into saved_reports (id, household_id, name, setup)
                          values (gen_random_uuid(), :h, 'Mine', '{}');
                        insert into sync_jobs (id, household_id, connection_id, state, run_after)
                          values (gen_random_uuid(), :h, :connection, 'queued', now());
                        insert into merchant_logos (id, household_id, merchant_key, attempted_at)
                          values (gen_random_uuid(), :h, 'coffee', now());
                        insert into invitations
                            (id, household_id, role, token_hash, created_by, expires_at)
                          values (gen_random_uuid(), :h, 'member', sha256(:email::bytea), :person,
                                  now());
                        """)
                .param("h", h)
                .param("person", person)
                .param("email", email)
                .param("connection", connection)
                .param("account", account)
                .param("out", out)
                .param("in", in)
                .param("rule", rule)
                .param("tag", tag)
                .param("category", category)
                .update();
    }
}
