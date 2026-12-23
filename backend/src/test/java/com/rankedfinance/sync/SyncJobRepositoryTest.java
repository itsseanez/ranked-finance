package com.rankedfinance.sync;

import static org.assertj.core.api.Assertions.assertThat;

import com.rankedfinance.TestDatabase;
import com.rankedfinance.TestHousehold;
import com.rankedfinance.TestOwner;
import com.rankedfinance.TestcontainersConfiguration;
import com.rankedfinance.user.UserRepository;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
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
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jdbc.test.autoconfigure.JdbcTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

// Not rolled back by the test framework: the two-worker test needs committed rows that other
// threads can see, so every test commits and @AfterEach empties the tables.
@JdbcTest
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({
    TestcontainersConfiguration.class,
    SyncJobRepository.class,
    ConnectionRepository.class,
    UserRepository.class
})
class SyncJobRepositoryTest {

    static final Instant NOW = Instant.parse("2026-12-05T10:00:00Z");

    @Autowired SyncJobRepository jobs;
    @Autowired ConnectionRepository connections;
    @Autowired JdbcClient jdbc;
    @Autowired PlatformTransactionManager txManager;

    UUID owner;
    UUID household;
    UUID connectionId;

    @BeforeEach
    void setUp() {
        owner = TestOwner.create(jdbc);
        household = TestOwner.householdOf(jdbc, owner);
        TestHousehold.enter(household);
        connectionId =
                connections.insert(
                        household, owner, "plaid", "item-1", "ins_1", "Bank", new byte[] {1});
    }

    @AfterEach
    void cleanUp() {
        TestDatabase.deleteAllRows(jdbc);
    }

    private int rows(String state) {
        return jdbc.sql("select count(*) from sync_jobs where state = :s")
                .param("s", state)
                .query(Integer.class)
                .single();
    }

    @Test
    void burstOfEnqueuesQueuesOneJob() {
        jobs.enqueue(household, connectionId, NOW);
        jobs.enqueue(household, connectionId, NOW);
        jobs.enqueue(household, connectionId, NOW);

        assertThat(rows("queued")).isEqualTo(1);
    }

    @Test
    void aRunningJobDoesNotBlockANewQueuedOne() {
        jobs.enqueue(household, connectionId, NOW);
        SyncJob running = jobs.claimNext(NOW).orElseThrow();
        assertThat(running.connectionId()).isEqualTo(connectionId);

        jobs.enqueue(household, connectionId, NOW);

        assertThat(rows("running")).isEqualTo(1);
        assertThat(rows("queued")).isEqualTo(1);
    }

    @Test
    void jobIsNotClaimedBeforeItsRunAfter() {
        jobs.enqueue(household, connectionId, NOW.plusSeconds(60));

        assertThat(jobs.claimNext(NOW)).isEmpty();
        assertThat(jobs.claimNext(NOW.plusSeconds(60))).isPresent();
    }

    @Test
    void twoWorkersNeverClaimTheSameJob() throws Exception {
        jobs.enqueue(household, connectionId, NOW);
        CountDownLatch bothClaimed = new CountDownLatch(2);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            List<Future<Optional<SyncJob>>> results =
                    List.of(
                            pool.submit(() -> claimHoldingTransaction(bothClaimed)),
                            pool.submit(() -> claimHoldingTransaction(bothClaimed)));
            long winners = 0;
            for (Future<Optional<SyncJob>> f : results) {
                if (f.get(10, TimeUnit.SECONDS).isPresent()) {
                    winners++;
                }
            }
            assertThat(winners).isEqualTo(1);
        } finally {
            pool.shutdownNow();
        }
    }

    // Each worker claims inside its own open transaction and keeps it open until both have tried,
    // so the second really does run while the first still holds the row lock.
    private Optional<SyncJob> claimHoldingTransaction(CountDownLatch bothClaimed) {
        return new TransactionTemplate(txManager)
                .execute(
                        status -> {
                            Optional<SyncJob> job = jobs.claimNext(NOW);
                            bothClaimed.countDown();
                            try {
                                if (!bothClaimed.await(5, TimeUnit.SECONDS)) {
                                    throw new IllegalStateException("other worker never claimed");
                                }
                            } catch (InterruptedException e) {
                                Thread.currentThread().interrupt();
                            }
                            return job;
                        });
    }

    // Plaid often sends a webhook while the first sync runs, so a running and a queued job for one
    // connection can coexist. Requeueing the running one must not break the one-queued index.
    @Test
    void retryWhileAnotherJobIsQueuedKeepsOneQueued() {
        jobs.enqueue(household, connectionId, NOW);
        SyncJob running = jobs.claimNext(NOW).orElseThrow();
        jobs.enqueue(household, connectionId, NOW);

        jobs.retry(household, running.id(), 1, NOW.plusSeconds(60), "unavailable");

        assertThat(rows("running")).isZero();
        assertThat(rows("queued")).isEqualTo(1);
        // The queued job waits for the backoff too, so a failing provider isn't hit straight away.
        assertThat(
                        jdbc.sql("select run_after from sync_jobs where state = 'queued'")
                                .query(java.sql.Timestamp.class)
                                .single()
                                .toInstant())
                .isEqualTo(NOW.plusSeconds(60));
    }

    @Test
    void resetRunningWhileAnotherJobIsQueuedKeepsOneQueued() {
        jobs.enqueue(household, connectionId, NOW);
        jobs.claimNext(NOW).orElseThrow();
        jobs.enqueue(household, connectionId, NOW);

        jobs.resetRunning(household);

        assertThat(rows("running")).isZero();
        assertThat(rows("queued")).isEqualTo(1);
    }

    @Test
    void retryFailCompleteAndResetRunning() {
        jobs.enqueue(household, connectionId, NOW);
        SyncJob job = jobs.claimNext(NOW).orElseThrow();
        assertThat(job.attempts()).isZero();

        jobs.retry(household, job.id(), 1, NOW.plusSeconds(30), "boom");
        assertThat(rows("queued")).isEqualTo(1);
        SyncJob again = jobs.claimNext(NOW.plusSeconds(30)).orElseThrow();
        assertThat(again.attempts()).isEqualTo(1);

        assertThat(jobs.resetRunning(household)).isEqualTo(1);
        assertThat(rows("queued")).isEqualTo(1);

        SyncJob third = jobs.claimNext(NOW.plusSeconds(60)).orElseThrow();
        jobs.fail(household, third.id(), 2, "gave up");
        assertThat(rows("failed")).isEqualTo(1);

        jobs.enqueue(household, connectionId, NOW);
        SyncJob last = jobs.claimNext(NOW).orElseThrow();
        jobs.complete(household, last.id());
        assertThat(rows("running")).isZero();
    }

    @Test
    void jobsCarryTheirHouseholdAndAreChangedOnlyWithinIt() {
        UUID other =
                TestOwner.householdOf(jdbc, TestOwner.createPerson(jdbc, "o@example.com", "O"));
        // A connection of another household can't be queued here.
        jobs.enqueue(other, connectionId, NOW);
        assertThat(rows("queued")).isZero();

        jobs.enqueue(household, connectionId, NOW);
        SyncJob job = jobs.claimNext(NOW).orElseThrow();
        assertThat(job.householdId()).isEqualTo(household);

        jobs.complete(other, job.id());
        jobs.fail(other, job.id(), 1, "nope");
        jobs.retry(other, job.id(), 1, NOW, "nope");
        assertThat(jobs.resetRunning(other)).isZero();
        assertThat(rows("running")).isEqualTo(1);

        jobs.retry(household, job.id(), 1, NOW, "unavailable");
        assertThat(
                        jdbc.sql("select household_id from sync_jobs where state = 'queued'")
                                .query(UUID.class)
                                .single())
                .isEqualTo(household);
    }
}
