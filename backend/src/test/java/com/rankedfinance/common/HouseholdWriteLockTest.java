package com.rankedfinance.common;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.rankedfinance.TestDatabase;
import com.rankedfinance.TestOwner;
import com.rankedfinance.TestcontainersConfiguration;
import java.sql.SQLException;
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
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.IllegalTransactionStateException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The per-household write lock, against real Postgres. Runs outside a test transaction
 * (NOT_SUPPORTED) so each thread holds its own. A short lock_timeout turns "would block" into a
 * fast, certain error instead of a sleep.
 */
@JdbcTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@Import({TestcontainersConfiguration.class, HouseholdWriteLock.class})
class HouseholdWriteLockTest {

    @Autowired HouseholdWriteLock writeLock;
    @Autowired JdbcClient jdbc;
    @Autowired PlatformTransactionManager transactionManager;

    final UUID householdA = UUID.randomUUID();
    final UUID householdB = UUID.randomUUID();
    ExecutorService pool;
    TransactionTemplate tx;
    CountDownLatch held;
    CountDownLatch release;
    Future<?> holder;

    @BeforeEach
    void setUp() {
        TestDatabase.deleteAllRows(jdbc);
        pool = Executors.newSingleThreadExecutor();
        tx = new TransactionTemplate(transactionManager);
        held = new CountDownLatch(1);
        release = new CountDownLatch(1);
    }

    @AfterEach
    void releaseIt() {
        release.countDown();
        pool.shutdownNow();
        TestDatabase.deleteAllRows(jdbc);
    }

    /** Another thread takes the lock with {@code take} and keeps it until {@code release}. */
    private void holdOnAnotherThread(Runnable take) throws InterruptedException {
        holder =
                pool.submit(
                        () ->
                                tx.executeWithoutResult(
                                        s -> {
                                            take.run();
                                            held.countDown();
                                            await(release);
                                        }));
        assertThat(held.await(10, TimeUnit.SECONDS)).isTrue();
    }

    @Test
    void twoWritersOfOneHouseholdSerialize() throws Exception {
        holdOnAnotherThread(() -> writeLock.lock(householdA));

        assertWaits(() -> writeLock.lock(householdA));

        release.countDown();
        holder.get(10, TimeUnit.SECONDS);
        lockWithin200ms(() -> writeLock.lock(householdA));
    }

    @Test
    void anotherHouseholdsWriterDoesNotWait() throws Exception {
        holdOnAnotherThread(() -> writeLock.lock(householdA));

        lockWithin200ms(() -> writeLock.lock(householdB));
    }

    @Test
    void twoPeopleOfOneHouseholdSerializeUntilCallersPassTheHousehold() throws Exception {
        UUID owner = TestOwner.create(jdbc);
        UUID household = TestOwner.householdOf(jdbc, owner);
        UUID member = TestOwner.addMember(jdbc, household, "member@example.com", "Member");
        holdOnAnotherThread(() -> writeLock.lockForUser(owner));

        assertWaits(() -> writeLock.lockForUser(member));
        // The same key as the household's own lock, so new and old callers serialize too.
        assertWaits(() -> writeLock.lock(household));
    }

    @Test
    void takingItAgainInTheSameTransactionDoesNotWait() {
        lockWithin200ms(
                () -> {
                    writeLock.lock(householdB);
                    writeLock.lock(householdB);
                });
    }

    @Test
    void itNeedsATransaction() {
        assertThatThrownBy(() -> writeLock.lock(householdB))
                .isInstanceOf(IllegalTransactionStateException.class);
        assertThatThrownBy(() -> writeLock.lockForUser(householdB))
                .isInstanceOf(IllegalTransactionStateException.class);
    }

    private void assertWaits(Runnable take) {
        // 55P03 is lock_not_available: the lock timeout, not some other failure. This Spring
        // version doesn't translate it to CannotAcquireLockException, so check the SQL state.
        assertThatThrownBy(() -> lockWithin200ms(take))
                .isInstanceOf(DataAccessException.class)
                .rootCause()
                .isInstanceOfSatisfying(
                        SQLException.class, e -> assertThat(e.getSQLState()).isEqualTo("55P03"));
    }

    private void lockWithin200ms(Runnable take) {
        tx.executeWithoutResult(
                s -> {
                    jdbc.sql("set local lock_timeout = '200ms'").update();
                    take.run();
                });
    }

    private static void await(CountDownLatch latch) {
        try {
            if (!latch.await(10, TimeUnit.SECONDS)) {
                throw new IllegalStateException("never released");
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }
}
