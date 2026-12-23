package com.rankedfinance.categories;

import static org.assertj.core.api.Assertions.assertThat;

import com.rankedfinance.TestDatabase;
import com.rankedfinance.TestHousehold;
import com.rankedfinance.TestOwner;
import com.rankedfinance.TestcontainersConfiguration;
import com.rankedfinance.accounts.AccountKind;
import com.rankedfinance.accounts.AccountRepository;
import com.rankedfinance.accounts.NewManualAccount;
import com.rankedfinance.accounts.UpdateReminder;
import com.rankedfinance.user.UserRepository;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.Set;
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

/**
 * Two recomputes of the same month in two transactions at once (a Review change on an HTTP thread
 * and a webhook sync). Runs outside a test transaction (NOT_SUPPORTED) so each thread commits its
 * own, and empties the tables afterwards.
 */
@JdbcTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@Import({
    com.rankedfinance.common.HouseholdWriteLock.class,
    TestcontainersConfiguration.class,
    MonthlyTotalsRepository.class,
    CategoryRepository.class,
    StarterData.class,
    AccountRepository.class,
    UserRepository.class
})
class MonthlyTotalsConcurrencyTest {

    static final YearMonth NOV = YearMonth.of(2026, 11);

    @Autowired MonthlyTotalsRepository totals;
    @Autowired CategoryRepository categories;
    @Autowired StarterData starterData;
    @Autowired AccountRepository accounts;
    @Autowired JdbcClient jdbc;
    @Autowired PlatformTransactionManager transactionManager;

    UUID owner;
    UUID checking;
    ExecutorService pool;

    @BeforeEach
    void setUp() {
        starterData.load();
        owner = TestOwner.create(jdbc);
        TestHousehold.enter(TestOwner.householdOf(jdbc, owner));
        checking =
                accounts.insertManual(
                        TestOwner.householdOf(jdbc, owner),
                        owner,
                        new NewManualAccount(
                                "Checking",
                                null,
                                null,
                                AccountKind.CASH,
                                "USD",
                                null,
                                null,
                                UpdateReminder.MONTHLY));
        jdbc.sql(
                        """
                        insert into transactions (id, household_id, account_id, provider_transaction_id,
                          date, amount, currency, pending, description, category_id)
                        values (:id, (select household_id from accounts where id = :a), :a, 'p1', :date, -12.50, 'USD', false, 'x', :c)
                        """)
                .param("id", UUID.randomUUID())
                .param("a", checking)
                .param("date", LocalDate.of(2026, 11, 10))
                .param("c", categories.findByKey("food.coffee").orElseThrow().id())
                .update();
        totals.recompute(TestOwner.householdOf(jdbc, owner), Set.of(NOV));
        pool = Executors.newFixedThreadPool(2);
    }

    @AfterEach
    void cleanUp() {
        pool.shutdownNow();
        TestDatabase.deleteAllRows(jdbc);
    }

    @Test
    void twoRecomputesOfTheSameMonthBothComplete() throws Exception {
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        CountDownLatch firstRecomputed = new CountDownLatch(1);
        CountDownLatch releaseFirst = new CountDownLatch(1);

        // The first recompute runs and keeps its transaction open until released.
        Future<?> first =
                pool.submit(
                        () ->
                                tx.executeWithoutResult(
                                        s -> {
                                            totals.recompute(
                                                    TestOwner.householdOf(jdbc, owner),
                                                    Set.of(NOV));
                                            firstRecomputed.countDown();
                                            await(releaseFirst);
                                        }));
        assertThat(firstRecomputed.await(10, TimeUnit.SECONDS)).isTrue();
        // The second starts while the first is still open, and must wait for it.
        Future<?> second =
                pool.submit(
                        () ->
                                tx.executeWithoutResult(
                                        s ->
                                                totals.recompute(
                                                        TestOwner.householdOf(jdbc, owner),
                                                        Set.of(NOV))));
        awaitAWaitingLock();
        releaseFirst.countDown();

        first.get(10, TimeUnit.SECONDS);
        second.get(10, TimeUnit.SECONDS);
        assertThat(totals.summary(TestOwner.householdOf(jdbc, owner), NOV).spending())
                .isEqualByComparingTo("12.50");
    }

    /** Waits (at most 10 s) until some session is blocked on a lock: the second recompute. */
    private void awaitAWaitingLock() throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (System.nanoTime() < deadline) {
            Long waiting =
                    jdbc.sql("select count(*) from pg_locks where not granted")
                            .query(Long.class)
                            .single();
            if (waiting > 0) {
                return;
            }
            Thread.sleep(20);
        }
        throw new AssertionError("the second recompute never waited for the first");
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
