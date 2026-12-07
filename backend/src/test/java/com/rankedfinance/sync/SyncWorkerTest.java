package com.rankedfinance.sync;

import static org.assertj.core.api.Assertions.assertThat;

import com.rankedfinance.TestDatabase;
import com.rankedfinance.TestOwner;
import com.rankedfinance.TestcontainersConfiguration;
import com.rankedfinance.user.UserRepository;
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
    @Autowired UserRepository users;
    @Autowired JdbcClient jdbc;

    UUID owner;
    UUID connection;

    @BeforeEach
    void setUp() {
        fake.reset();
        owner = TestOwner.create(users);
        connection =
                connections.insert(owner, "plaid", "item-1", "ins_1", "Bank", cipher.encrypt("s"));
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
        jobs.enqueue(owner, connection, NOW);

        worker.drain();

        assertThat(jobRows())
                .containsExactly(new JobRow("queued", 1, NOW.plus(Duration.ofMinutes(1))));
        assertThat(fake.listAccountsCalls).hasValue(1);
        assertThat(connections.findById(owner, connection).orElseThrow().lastSyncAttemptAt())
                .isEqualTo(NOW);
    }

    @Test
    void loginRequiredIsNotRetried() {
        fake.listAccountsFailure = new ProviderException(ProviderException.Kind.LOGIN_REQUIRED);
        jobs.enqueue(owner, connection, NOW);

        worker.drain();

        assertThat(jobRows()).isEmpty();
        assertThat(connections.findById(owner, connection).orElseThrow().status())
                .isEqualTo("needs_reconnect");
    }

    @Test
    void successCompletesTheJob() {
        jobs.enqueue(owner, connection, NOW);

        worker.drain();

        assertThat(jobRows()).isEmpty();
        assertThat(fake.listAccountsCalls).hasValue(1);
    }

    // The ranks module listens for the sync's commit, so new balances reach the rank at once.
    @Test
    void aSyncThatCommitsHasTheRankEvaluated() {
        jobs.enqueue(owner, connection, NOW);

        worker.drain();

        assertThat(
                        jdbc.sql("select count(*) from rank_days where user_id = :u")
                                .param("u", owner)
                                .query(Integer.class)
                                .single())
                .isEqualTo(1);
    }

    @Test
    void eighthFailureMarksTheJobFailed() {
        fake.listAccountsFailure = new ProviderException(ProviderException.Kind.FAILED);
        jobs.enqueue(owner, connection, NOW);
        jdbc.sql("update sync_jobs set attempts = 7").update();

        worker.drain();

        assertThat(jobRows()).containsExactly(new JobRow("failed", 8, NOW));
    }

    @Test
    void anUnexpectedExceptionIsRetriedLikeAFailure() {
        fake.listAccountsFailure = null;
        fake.batch = null; // makes the syncer throw a NullPointerException
        jobs.enqueue(owner, connection, NOW);

        worker.drain();

        assertThat(jobRows())
                .containsExactly(new JobRow("queued", 1, NOW.plus(Duration.ofMinutes(1))));
    }

    @Test
    void aFailingJobWithAQueuedSiblingLeavesOneQueuedJob() throws Exception {
        fake.listAccountsFailure = new ProviderException(ProviderException.Kind.UNAVAILABLE);
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        fake.blockFirstListAccounts(entered, release);
        jobs.enqueue(owner, connection, NOW);

        ExecutorService pool = Executors.newSingleThreadExecutor();
        try {
            Future<?> draining = pool.submit(worker::drain);
            assertThat(entered.await(10, TimeUnit.SECONDS)).isTrue();
            // A webhook arrives while the first sync runs.
            jobs.enqueue(owner, connection, NOW.plus(Duration.ofHours(1)));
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
        jobs.enqueue(owner, connection, NOW);
        jdbc.sql("update sync_jobs set state = 'running'").update();
        jobs.enqueue(owner, connection, NOW);

        worker.onStartup();

        assertThat(jdbc.sql("select state from sync_jobs").query(String.class).list())
                .containsExactly("queued");
    }

    @Test
    void catchUpQueuesConnectionsNotTriedForADay() {
        UUID stale =
                connections.insert(
                        owner, "plaid", "item-2", "ins_2", "Bank 2", cipher.encrypt("s"));
        connections.markSyncAttempt(owner, stale, NOW.minus(Duration.ofHours(25)));
        UUID recent =
                connections.insert(
                        owner, "plaid", "item-3", "ins_3", "Bank 3", cipher.encrypt("s"));
        connections.markSyncAttempt(owner, recent, NOW.minus(Duration.ofHours(2)));

        worker.catchUp();

        // The never-tried connection from setUp and the stale one, not the recent one.
        List<UUID> queued =
                jdbc.sql("select connection_id from sync_jobs where state = 'queued'")
                        .query(UUID.class)
                        .list();
        assertThat(queued).containsExactlyInAnyOrder(connection, stale);
    }

    @Test
    void startupRequeuesJobsLeftRunning() {
        jobs.enqueue(owner, connection, NOW.plus(Duration.ofDays(1)));
        jdbc.sql("update sync_jobs set state = 'running'").update();
        connections.markSyncAttempt(owner, connection, NOW);

        worker.onStartup();

        assertThat(jobRows())
                .containsExactly(new JobRow("queued", 0, NOW.plus(Duration.ofDays(1))));
    }
}
