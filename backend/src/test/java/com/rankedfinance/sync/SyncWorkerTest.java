package com.rankedfinance.sync;

import static org.assertj.core.api.Assertions.assertThat;

import com.rankedfinance.TestDatabase;
import com.rankedfinance.TestHousehold;
import com.rankedfinance.TestOwner;
import com.rankedfinance.TestcontainersConfiguration;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.simple.JdbcClient;

/** The real syncer and database with a fake provider; the worker's methods are called directly. */
@SpringBootTest(properties = "app.encryption.key=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=")
@Import({TestcontainersConfiguration.class, SyncWorkerTest.Config.class})
class SyncWorkerTest {

    static final Instant NOW = Instant.parse("2026-12-06T07:30:00Z");

    @TestConfiguration
    static class Config {
        @Bean
        @Primary
        Clock fixedClock() {
            return Clock.fixed(NOW, ZoneOffset.UTC);
        }

        @Bean
        FakeDataProvider fakeDataProvider() {
            return new FakeDataProvider();
        }
    }

    @Autowired SyncWorker worker;
    @Autowired FakeDataProvider fake;
    @Autowired TokenCipher cipher;
    @Autowired ConnectionRepository connections;
    @Autowired SyncJobRepository jobs;
    @Autowired JdbcClient jdbc;

    UUID owner;
    UUID household;
    UUID connection;

    @BeforeEach
    void setUp() {
        fake.reset();
        owner = TestOwner.create(jdbc);
        household = TestOwner.householdOf(jdbc, owner);
        TestHousehold.enter(household);
        connection =
                connections.insert(
                        household, owner, "plaid", "item-1", "ins_1", "Bank", cipher.encrypt("s"));
    }

    @AfterEach
    void cleanUp() {
        TestDatabase.deleteAllRows(jdbc);
    }

    record JobRow(String state, int attempts, Instant runAfter) {}

    List<JobRow> jobRows() {
        return jdbc.sql("select state, attempts, run_after from sync_jobs")
                .query(
                        (rs, n) ->
                                new JobRow(
                                        rs.getString("state"),
                                        rs.getInt("attempts"),
                                        rs.getTimestamp("run_after").toInstant()))
                .list();
    }

    @Test
    void unavailableIsRetriedAfterAMinute() {
        fake.listAccountsFailure = new ProviderException(ProviderException.Kind.UNAVAILABLE);
        jobs.enqueue(household, connection, NOW);

        TestHousehold.runWithNone(worker::drain);

        assertThat(jobRows())
                .containsExactly(new JobRow("queued", 1, NOW.plus(Duration.ofMinutes(1))));
        assertThat(fake.listAccountsCalls).hasValue(1);
        assertThat(connections.findById(household, connection).orElseThrow().lastSyncAttemptAt())
                .isEqualTo(NOW);
    }

    @Test
    void loginRequiredIsNotRetried() {
        fake.listAccountsFailure = new ProviderException(ProviderException.Kind.LOGIN_REQUIRED);
        jobs.enqueue(household, connection, NOW);

        TestHousehold.runWithNone(worker::drain);

        assertThat(jobRows()).isEmpty();
        assertThat(connections.findById(household, connection).orElseThrow().status())
                .isEqualTo("needs_reconnect");
    }

    @Test
    void successCompletesTheJob() {
        jobs.enqueue(household, connection, NOW);

        TestHousehold.runWithNone(worker::drain);

        assertThat(jobRows()).isEmpty();
        assertThat(fake.listAccountsCalls).hasValue(1);
    }

    // The ranks module listens for the sync's commit, so new balances reach the rank at once.
    @Test
    void aSyncThatCommitsHasTheRankEvaluated() {
        jobs.enqueue(household, connection, NOW);

        TestHousehold.runWithNone(worker::drain);

        assertThat(
                        jdbc.sql("select count(*) from rank_days where household_id = :h")
                                .param("h", household)
                                .query(Integer.class)
                                .single())
                .isEqualTo(1);
    }

    @Test
    void eighthFailureMarksTheJobFailed() {
        fake.listAccountsFailure = new ProviderException(ProviderException.Kind.FAILED);
        jobs.enqueue(household, connection, NOW);
        jdbc.sql("update sync_jobs set attempts = 7").update();

        TestHousehold.runWithNone(worker::drain);

        assertThat(jobRows()).containsExactly(new JobRow("failed", 8, NOW));
    }

    @Test
    void anUnexpectedExceptionIsRetriedLikeAFailure() {
        fake.listAccountsFailure = null;
        fake.batch = null; // makes the syncer throw a NullPointerException
        jobs.enqueue(household, connection, NOW);

        TestHousehold.runWithNone(worker::drain);

        assertThat(jobRows())
                .containsExactly(new JobRow("queued", 1, NOW.plus(Duration.ofMinutes(1))));
    }

    @Test
    void aFailingJobWithAQueuedSiblingLeavesOneQueuedJob() throws Exception {
        fake.listAccountsFailure = new ProviderException(ProviderException.Kind.UNAVAILABLE);
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        fake.blockFirstListAccounts(entered, release);
        jobs.enqueue(household, connection, NOW);

        ExecutorService pool = Executors.newSingleThreadExecutor();
        try {
            Future<?> draining = pool.submit(worker::drain);
            assertThat(entered.await(10, TimeUnit.SECONDS)).isTrue();
            // A webhook arrives while the first sync runs.
            jobs.enqueue(household, connection, NOW.plus(Duration.ofHours(1)));
            release.countDown();
            draining.get(10, TimeUnit.SECONDS);
        } finally {
            pool.shutdownNow();
        }

        assertThat(jobRows())
                .containsExactly(new JobRow("queued", 0, NOW.plus(Duration.ofHours(1))));
    }

    @Test
    void startupWithAQueuedSiblingLeavesOneQueuedJob() {
        jobs.enqueue(household, connection, NOW);
        jdbc.sql("update sync_jobs set state = 'running'").update();
        jobs.enqueue(household, connection, NOW);

        TestHousehold.runWithNone(worker::onStartup);

        assertThat(jdbc.sql("select state from sync_jobs").query(String.class).list())
                .containsExactly("queued");
    }

    @Test
    void catchUpQueuesConnectionsNotTriedForADay() {
        UUID stale =
                connections.insert(
                        household,
                        owner,
                        "plaid",
                        "item-2",
                        "ins_2",
                        "Bank 2",
                        cipher.encrypt("s"));
        connections.markSyncAttempt(household, stale, NOW.minus(Duration.ofHours(25)));
        UUID recent =
                connections.insert(
                        household,
                        owner,
                        "plaid",
                        "item-3",
                        "ins_3",
                        "Bank 3",
                        cipher.encrypt("s"));
        connections.markSyncAttempt(household, recent, NOW.minus(Duration.ofHours(2)));

        TestHousehold.runWithNone(worker::catchUp);

        // The never-tried connection from setUp and the stale one, not the recent one.
        List<UUID> queued =
                jdbc.sql("select connection_id from sync_jobs where state = 'queued'")
                        .query(UUID.class)
                        .list();
        assertThat(queued).containsExactlyInAnyOrder(connection, stale);
    }

    @Test
    void startupRequeuesJobsLeftRunning() {
        jobs.enqueue(household, connection, NOW.plus(Duration.ofDays(1)));
        jdbc.sql("update sync_jobs set state = 'running'").update();
        connections.markSyncAttempt(household, connection, NOW);

        TestHousehold.runWithNone(worker::onStartup);

        assertThat(jobRows())
                .containsExactly(new JobRow("queued", 0, NOW.plus(Duration.ofDays(1))));
    }

    @Test
    void workerSyncsEachJobInItsOwnHousehold() {
        UUID ownersHousehold = household;
        UUID bob = TestOwner.createPerson(jdbc, "bob@example.com", "Bob");
        UUID bobsHousehold = TestOwner.householdOf(jdbc, bob);
        UUID bobsConnection =
                TestHousehold.call(
                        bobsHousehold,
                        () ->
                                connections.insert(
                                        bobsHousehold,
                                        bob,
                                        "plaid",
                                        "item-b",
                                        "ins_1",
                                        "Bank",
                                        cipher.encrypt("b")));
        // Bob now works in the owner's household too; his bank still belongs to his own.
        new com.rankedfinance.user.MembershipRepository(jdbc)
                .add(ownersHousehold, bob, com.rankedfinance.user.Role.MEMBER);
        new com.rankedfinance.user.UserRepository(jdbc).setCurrentHousehold(bob, ownersHousehold);
        fake.accounts =
                List.of(
                        ConnectionSyncerTest.account(
                                "acc-1",
                                "Checking",
                                com.rankedfinance.accounts.AccountKind.CASH,
                                true,
                                "USD",
                                "10.00"));
        jobs.enqueue(household, connection, NOW);
        TestHousehold.run(
                bobsHousehold,
                () -> jobs.enqueue(bobsHousehold, bobsConnection, NOW.minusSeconds(1)));

        TestHousehold.runWithNone(worker::drain);

        assertThat(jobRows()).isEmpty();
        assertThat(TestHousehold.call(bobsHousehold, this::jobRows)).isEmpty();
        assertThat(fake.householdsSeen)
                .containsExactly(bobsHousehold.toString(), ownersHousehold.toString());
        assertThat(householdOfAccountOn(connection)).isEqualTo(ownersHousehold);
        assertThat(TestHousehold.call(bobsHousehold, () -> householdOfAccountOn(bobsConnection)))
                .isEqualTo(bobsHousehold);
    }

    private UUID householdOfAccountOn(UUID connectionId) {
        return jdbc.sql("select household_id from accounts where connection_id = :c")
                .param("c", connectionId)
                .query(UUID.class)
                .single();
    }

    @Test
    void catchUpAndStartupWorkInEveryHousehold() {
        UUID bob = TestOwner.createPerson(jdbc, "bob@example.com", "Bob");
        UUID bobsHousehold = TestOwner.householdOf(jdbc, bob);
        UUID bobsConnection =
                TestHousehold.call(
                        bobsHousehold,
                        () ->
                                connections.insert(
                                        bobsHousehold,
                                        bob,
                                        "plaid",
                                        "item-b",
                                        "ins_1",
                                        "Bank",
                                        cipher.encrypt("b")));
        jobs.enqueue(household, connection, NOW);
        jdbc.sql("update sync_jobs set state = 'running'").update();

        TestHousehold.runWithNone(worker::onStartup);

        assertThat(queuedJobs()).containsExactly(household + " " + connection);
        assertThat(TestHousehold.call(bobsHousehold, this::queuedJobs))
                .containsExactly(bobsHousehold + " " + bobsConnection);
    }

    private List<String> queuedJobs() {
        return jdbc.sql(
                        """
                        select household_id || ' ' || connection_id
                        from sync_jobs where state = 'queued'
                        """)
                .query(String.class)
                .list();
    }
}
