package com.rankedfinance.common;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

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
 * The per-user write lock, against real Postgres. Runs outside a test transaction (NOT_SUPPORTED)
 * so each thread holds its own. A short lock_timeout turns "would block" into a fast, certain error
 * instead of a sleep.
 */
@JdbcTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@Import({TestcontainersConfiguration.class, UserWriteLock.class})
class UserWriteLockTest {

    @Autowired UserWriteLock userWriteLock;
    @Autowired JdbcClient jdbc;
    @Autowired PlatformTransactionManager transactionManager;

    final UUID alice = UUID.randomUUID();
    final UUID bob = UUID.randomUUID();
    ExecutorService pool;
    TransactionTemplate tx;
    CountDownLatch held;
    CountDownLatch release;
    Future<?> holder;

    @BeforeEach
    void holdAlicesLock() throws InterruptedException {
        pool = Executors.newSingleThreadExecutor();
        tx = new TransactionTemplate(transactionManager);
        held = new CountDownLatch(1);
        release = new CountDownLatch(1);
        holder =
                pool.submit(
                        () ->
                                tx.executeWithoutResult(
                                        s -> {
                                            userWriteLock.lock(alice);
                                            held.countDown();
                                            await(release);
                                        }));
        assertThat(held.await(10, TimeUnit.SECONDS)).isTrue();
    }

    @AfterEach
    void releaseIt() {
        release.countDown();
        pool.shutdownNow();
    }

    @Test
    void theSameUsersSecondWriterWaits() throws Exception {
        // 55P03 is lock_not_available: the lock timeout, not some other failure. This Spring
        // version doesn't translate it to CannotAcquireLockException, so check the SQL state.
        assertThatThrownBy(() -> lockWithin200ms(alice))
                .isInstanceOf(DataAccessException.class)
                .rootCause()
                .isInstanceOfSatisfying(
                        SQLException.class, e -> assertThat(e.getSQLState()).isEqualTo("55P03"));

        release.countDown();
        holder.get(10, TimeUnit.SECONDS);
        lockWithin200ms(alice);
    }

    @Test
    void anotherUsersWriterDoesNotWait() {
        lockWithin200ms(bob);
    }

    @Test
    void takingItAgainInTheSameTransactionDoesNotWait() {
        tx.executeWithoutResult(
                s -> {
                    jdbc.sql("set local lock_timeout = '200ms'").update();
                    userWriteLock.lock(bob);
                    userWriteLock.lock(bob);
                });
    }

    @Test
    void itNeedsATransaction() {
        assertThatThrownBy(() -> userWriteLock.lock(bob))
                .isInstanceOf(IllegalTransactionStateException.class);
    }

    private void lockWithin200ms(UUID userId) {
        tx.executeWithoutResult(
                s -> {
                    jdbc.sql("set local lock_timeout = '200ms'").update();
                    userWriteLock.lock(userId);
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
