package com.rankedfinance.sync;

import static org.assertj.core.api.Assertions.assertThat;

import com.rankedfinance.TestHousehold;
import com.rankedfinance.TestOwner;
import com.rankedfinance.TestcontainersConfiguration;
import com.rankedfinance.common.HouseholdContext;
import com.rankedfinance.user.UserRepository;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jdbc.test.autoconfigure.JdbcTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * The two narrow lookups (V36) that work which starts with no household uses to find one: a
 * webhook's connection, and the next sync job. They run here as the app's own role (the test
 * DataSource connects as {@code rankedfinance_app}), with no household set.
 */
@JdbcTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({
    TestcontainersConfiguration.class,
    ConnectionRepository.class,
    SyncJobRepository.class,
    UserRepository.class
})
class HouseholdLookupTest {

    static final Instant NOW = Instant.parse("2026-12-05T10:00:00Z");

    @Autowired ConnectionRepository connections;
    @Autowired SyncJobRepository jobs;
    @Autowired JdbcClient jdbc;

    UUID a;
    UUID b;
    UUID inA;
    UUID inB;

    @BeforeEach
    void setUp() {
        UUID ann = TestOwner.createPerson(jdbc, "ann@example.com", "Ann");
        UUID bob = TestOwner.createPerson(jdbc, "bob@example.com", "Bob");
        a = TestOwner.householdOf(jdbc, ann);
        b = TestOwner.householdOf(jdbc, bob);
        inA =
                TestHousehold.call(
                        a,
                        () ->
                                connections.insert(
                                        a,
                                        ann,
                                        "plaid",
                                        "item-a",
                                        "ins_1",
                                        "Bank",
                                        new byte[] {1}));
        inB =
                TestHousehold.call(
                        b,
                        () ->
                                connections.insert(
                                        b,
                                        bob,
                                        "plaid",
                                        "item-b",
                                        "ins_1",
                                        "Bank",
                                        new byte[] {1}));
    }

    @Test
    void theAppRunsAsItsOwnRole() {
        assertThat(jdbc.sql("select current_user").query(String.class).single())
                .isEqualTo("rankedfinance_app");
    }

    @Test
    void householdForConnectionFindsItWithNoContext() {
        assertThat(HouseholdContext.current()).isEmpty();

        assertThat(connections.householdFor("plaid", "item-a")).contains(a);
        assertThat(connections.householdFor("plaid", "item-b")).contains(b);
        assertThat(connections.householdFor("plaid", "item-unknown")).isEmpty();
        assertThat(connections.householdFor("simplefin", "item-a")).isEmpty();
    }

    @Test
    void claimNextSyncJobReturnsTheJobsHousehold() {
        TestHousehold.run(b, () -> jobs.enqueue(b, inB, NOW.minusSeconds(60)));
        TestHousehold.run(a, () -> jobs.enqueue(a, inA, NOW));

        SyncJob first = jobs.claimNext(NOW).orElseThrow();
        SyncJob second = jobs.claimNext(NOW).orElseThrow();

        // Oldest run_after first, as before the move into the function.
        assertThat(first.householdId()).isEqualTo(b);
        assertThat(first.connectionId()).isEqualTo(inB);
        assertThat(second.householdId()).isEqualTo(a);
        assertThat(jobs.claimNext(NOW)).isEmpty();
        for (UUID household : List.of(a, b)) {
            TestHousehold.run(
                    household,
                    () ->
                            assertThat(
                                            jdbc.sql("select state from sync_jobs")
                                                    .query(String.class)
                                                    .list())
                                    .containsExactly("running"));
        }
    }

    @Test
    void theLimitCountsEveryHouseholdsConnections() {
        // Plaid's Trial plan limits the server's lifetime connections, not one household's.
        assertThat(connections.countAll("plaid")).isEqualTo(2);
        assertThat(connections.countAll("simplefin")).isZero();
    }

    @Test
    void lookupsAreDefinerFunctionsPinnedToPublicAndOnlyTheAppMayRunThem() {
        List<String> names =
                List.of("household_for_connection", "claim_next_sync_job", "connection_count");
        for (String name : names) {
            var row =
                    jdbc.sql(
                                    """
                                    select p.prosecdef, pg_get_userbyid(p.proowner) as owner,
                                           array_to_string(p.proconfig, ',') as config,
                                           has_function_privilege('rankedfinance_app', p.oid,
                                                                  'execute') as app,
                                           has_function_privilege('public', p.oid,
                                                                  'execute') as everyone
                                    from pg_proc p where p.proname = :name
                                    """)
                            .param("name", name)
                            .query()
                            .singleRow();
            assertThat(row.get("prosecdef")).as(name).isEqualTo(true);
            assertThat(row.get("owner")).as(name).isEqualTo("rankedfinance");
            assertThat((String) row.get("config"))
                    .as(name)
                    .isEqualTo("search_path=public, pg_temp");
            assertThat(row.get("app")).as(name).isEqualTo(true);
            assertThat(row.get("everyone")).as(name).isEqualTo(false);
        }
    }
}
