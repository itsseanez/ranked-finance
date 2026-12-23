package com.rankedfinance.accounts;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.rankedfinance.FixedClock;
import com.rankedfinance.TestDatabase;
import com.rankedfinance.TestHousehold;
import com.rankedfinance.TestOwner;
import com.rankedfinance.TestcontainersConfiguration;
import com.rankedfinance.common.HouseholdWriteLock;
import com.rankedfinance.errors.ApiException;
import com.rankedfinance.errors.ErrorCode;
import com.rankedfinance.networth.NetWorthPoint;
import com.rankedfinance.networth.NetWorthRange;
import com.rankedfinance.networth.NetWorthService;
import com.rankedfinance.plan.PlanRepository;
import com.rankedfinance.sync.ConnectionRepository;
import com.rankedfinance.user.UserRepository;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

// Permanent delete runs through the whole app (the totals listener, the rank listener), so this is
// a full-context test. The clock is frozen so "today" is 2026-11-27 in Los Angeles.
@SpringBootTest
@Import({TestcontainersConfiguration.class, FixedClock.class})
class AccountServiceTest {

    static final LocalDate TODAY = LocalDate.of(2026, 11, 27);

    @Autowired AccountService service;
    @Autowired AccountRepository accounts;
    @Autowired ConnectionRepository connections;
    @Autowired NetWorthService netWorth;
    @Autowired PlanRepository plan;
    @Autowired UserRepository users;
    @Autowired JdbcClient jdbc;
    @Autowired HouseholdWriteLock writeLock;
    @Autowired PlatformTransactionManager transactionManager;

    UUID owner;
    UUID household;

    @BeforeEach
    void createOwner() {
        owner = TestOwner.create(jdbc);
        household = TestOwner.householdOf(jdbc, owner);
        TestHousehold.enter(household);
        jdbc.sql("update households set time_zone = 'America/Los_Angeles' where id = :id")
                .param("id", household)
                .update();
    }

    @AfterEach
    void deleteEverything() {
        TestDatabase.deleteAllRows(jdbc);
    }

    private UUID manual(String name) {
        return accounts.insertManual(
                household,
                owner,
                new NewManualAccount(
                        name,
                        null,
                        null,
                        AccountKind.CASH,
                        "USD",
                        null,
                        null,
                        UpdateReminder.MONTHLY));
    }

    private UUID linked(UUID connectionId, String providerAccountId, UUID duplicateOf) {
        return accounts.insertLinked(
                household,
                owner,
                new NewLinkedAccount(
                        connectionId,
                        providerAccountId,
                        "Linked",
                        "Bank",
                        "1234",
                        "depository",
                        "checking",
                        AccountKind.CASH,
                        true,
                        "USD",
                        null,
                        null,
                        null,
                        null,
                        null,
                        duplicateOf));
    }

    private void transaction(UUID accountId, LocalDate date, String amount) {
        UUID id = UUID.randomUUID();
        jdbc.sql(
                        """
                        insert into transactions (id, household_id, account_id, provider_transaction_id,
                          date, amount, currency, pending, description)
                        values (:id, (select household_id from accounts where id = :a), :a, :p, :date, :amount, 'USD', false, 'x')
                        """)
                .param("id", id)
                .param("a", accountId)
                .param("p", id.toString())
                .param("date", date)
                .param("amount", new BigDecimal(amount))
                .update();
    }

    private int count(String table, UUID accountId) {
        return jdbc.sql("select count(*) from " + table + " where account_id = :id")
                .param("id", accountId)
                .query(Integer.class)
                .single();
    }

    private String historyOn(LocalDate day) {
        return netWorth.history(household, NetWorthRange.THIRTY_DAYS).points().stream()
                .filter(p -> p.date().equals(day))
                .map(NetWorthPoint::value)
                .findFirst()
                .orElseThrow();
    }

    @Test
    void aManualAccountWithHistoryIsDeleted() {
        UUID kept = manual("Kept");
        accounts.upsertSnapshot(
                household, kept, LocalDate.of(2026, 11, 1), new BigDecimal("100.00"));
        UUID gone = manual("Gone");
        accounts.upsertSnapshot(
                household, gone, LocalDate.of(2026, 11, 1), new BigDecimal("50.00"));
        accounts.upsertSnapshot(
                household, gone, LocalDate.of(2026, 11, 20), new BigDecimal("250.00"));
        transaction(gone, LocalDate.of(2026, 11, 5), "-12.00");
        transaction(gone, LocalDate.of(2026, 10, 5), "-8.00");
        // History has a point on each day with snapshots, ending with today's live total.
        LocalDate day = LocalDate.of(2026, 11, 1);
        assertThat(historyOn(day)).isEqualTo("150.00");
        assertThat(historyOn(TODAY)).isEqualTo("350.00");

        service.delete(household, owner, gone);

        assertThat(accounts.findById(household, owner, gone)).isEmpty();
        assertThat(count("balance_snapshots", gone)).isZero();
        assertThat(count("transactions", gone)).isZero();
        assertThat(historyOn(day)).isEqualTo("100.00");
        assertThat(historyOn(TODAY)).isEqualTo("100.00");
    }

    @Test
    void aLinkedAccountIsDeletedAndTombstoned() {
        UUID connectionId =
                connections.insert(
                        TestOwner.householdOf(jdbc, owner),
                        owner,
                        "plaid",
                        "item-1",
                        "ins_1",
                        "Bank",
                        new byte[] {1});
        UUID id = linked(connectionId, "acc-1", null);
        accounts.setClosedOn(household, id, LocalDate.of(2026, 11, 2));

        service.delete(household, owner, id);

        assertThat(accounts.findById(household, owner, id)).isEmpty();
        assertThat(accounts.isTombstoned(household, connectionId, "acc-1")).isTrue();
        // The connection stays: it still counts toward the provider's limit.
        assertThat(connections.findById(TestOwner.householdOf(jdbc, owner), connectionId))
                .isPresent();
    }

    @Test
    void aDeleteRefusesWhenTheAccountMovedConnectionsWhileItWaited() throws Exception {
        UUID first =
                connections.insert(
                        TestOwner.householdOf(jdbc, owner),
                        owner,
                        "plaid",
                        "item-1",
                        "ins_1",
                        "Bank",
                        new byte[] {1});
        UUID second =
                connections.insert(
                        TestOwner.householdOf(jdbc, owner),
                        owner,
                        "plaid",
                        "item-2",
                        "ins_1",
                        "Bank",
                        new byte[] {2});
        UUID id = linked(first, "acc-1", null);
        // TransactionTemplate runs a lambda in its own transaction, like a function wrapped in
        // BEGIN ... COMMIT; each thread gets its own database connection.
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        CountDownLatch held = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            // Another writer holds the household's lock and moves the account to the second
            // connection, committing only once the delete is waiting for that lock.
            Future<?> mover =
                    pool.submit(
                            () ->
                                    TestHousehold.run(
                                            household,
                                            () ->
                                                    tx.executeWithoutResult(
                                                            s -> {
                                                                writeLock.lock(household);
                                                                jdbc.sql(
                                                                                "update accounts set connection_id"
                                                                                        + " = :c where id = :id")
                                                                        .param("c", second)
                                                                        .param("id", id)
                                                                        .update();
                                                                held.countDown();
                                                                await(release);
                                                            })));
            assertThat(held.await(10, TimeUnit.SECONDS)).isTrue();
            Future<?> deleter =
                    pool.submit(
                            () ->
                                    TestHousehold.run(
                                            household, () -> service.delete(household, owner, id)));
            awaitAWaitingAdvisoryLock();
            release.countDown();
            mover.get(10, TimeUnit.SECONDS);

            // Locking the second connection now would take a connection lock after the owner's,
            // the reverse of a sync's order; the delete refuses instead.
            assertThatThrownBy(() -> deleter.get(10, TimeUnit.SECONDS))
                    .isInstanceOf(ExecutionException.class)
                    .cause()
                    .isInstanceOfSatisfying(
                            ApiException.class,
                            e -> {
                                assertThat(e.code()).isEqualTo(ErrorCode.CONFLICT);
                                assertThat(e.getMessage())
                                        .isEqualTo("This account just changed. Try again.");
                            });
            assertThat(accounts.findById(household, owner, id)).isPresent();
        } finally {
            release.countDown();
            pool.shutdownNow();
        }
    }

    /** Polls until some transaction is queued for an advisory lock (the owner's write lock). */
    private void awaitAWaitingAdvisoryLock() throws InterruptedException {
        for (int i = 0; i < 1000; i++) {
            int waiting =
                    jdbc.sql(
                                    "select count(*) from pg_locks where locktype = 'advisory' and not granted")
                            .query(Integer.class)
                            .single();
            if (waiting > 0) {
                return;
            }
            Thread.sleep(10);
        }
        throw new IllegalStateException("the delete never waited for the owner's lock");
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

    @Test
    void aManualAccountLeavesNoTombstone() {
        UUID id = manual("Cash");

        service.delete(household, owner, id);

        assertThat(
                        jdbc.sql("select count(*) from deleted_provider_accounts")
                                .query(Integer.class)
                                .single())
                .isZero();
    }

    @Test
    void aGoalLinkedToTheAccountBecomesUnlinked() {
        UUID id = manual("Savings");
        UUID goal = plan.insertGoal(household, "Trip", new BigDecimal("500.00"), null, id, null);

        service.delete(household, owner, id);

        assertThat(plan.goal(household, goal).orElseThrow().accountId()).isNull();
    }

    @Test
    void aPossibleDuplicateOfTheAccountIsNoLongerAsked() {
        UUID handTyped = manual("Hand typed");
        UUID connectionId =
                connections.insert(
                        TestOwner.householdOf(jdbc, owner),
                        owner,
                        "plaid",
                        "item-1",
                        "ins_1",
                        "Bank",
                        new byte[] {1});
        UUID duplicate = linked(connectionId, "acc-1", handTyped);
        assertThat(
                        accounts.findById(household, owner, duplicate)
                                .orElseThrow()
                                .possibleDuplicateOf())
                .isEqualTo(handTyped);

        service.delete(household, owner, handTyped);

        assertThat(
                        accounts.findById(household, owner, duplicate)
                                .orElseThrow()
                                .possibleDuplicateOf())
                .isNull();
    }

    @Test
    void aPropertysLinkedLoanBecomesUnlinked() {
        UUID home =
                accounts.insertManual(
                        household,
                        owner,
                        new NewManualAccount(
                                "Home",
                                null,
                                null,
                                AccountKind.PROPERTY,
                                "USD",
                                null,
                                null,
                                UpdateReminder.MONTHLY));
        UUID loan =
                accounts.insertManual(
                        household,
                        owner,
                        new NewManualAccount(
                                "Mortgage",
                                null,
                                null,
                                AccountKind.DEBT,
                                "USD",
                                new BigDecimal("5.000"),
                                null,
                                UpdateReminder.MONTHLY,
                                DebtType.MORTGAGE));
        accounts.setLinkedLoan(household, home, loan);

        service.delete(household, owner, loan);

        assertThat(accounts.findById(household, owner, home).orElseThrow().linkedLoanId()).isNull();
    }

    @Test
    void rankHistoryIsUnchanged() {
        UUID id = manual("Savings");
        accounts.upsertSnapshot(household, id, LocalDate.of(2026, 1, 1), new BigDecimal("5000.00"));
        jdbc.sql(
                        """
                        insert into rank_history (id, household_id, date, rank, kind)
                        values (gen_random_uuid(), :h, '2026-01-01', null, 'started'),
                               (gen_random_uuid(), :h, '2026-03-01', 'bronze', 'earned')
                        """)
                .param("h", household)
                .update();
        List<Map<String, Object>> before = pastRankHistory();

        service.delete(household, owner, id);

        assertThat(pastRankHistory()).isEqualTo(before).hasSize(2);
    }

    private List<Map<String, Object>> pastRankHistory() {
        return jdbc.sql(
                        """
                        select id, date, rank, kind, comeback from rank_history
                        where household_id = :h and date < :today order by date
                        """)
                .param("h", household)
                .param("today", TODAY)
                .query()
                .listOfRows();
    }

    @Test
    void anotherUsersAccountIsNotFound() {
        UUID id = manual("Theirs");

        assertThatThrownBy(() -> service.delete(UUID.randomUUID(), owner, id))
                .isInstanceOfSatisfying(
                        ApiException.class,
                        e -> assertThat(e.code()).isEqualTo(ErrorCode.NOT_FOUND));
        assertThat(accounts.findById(household, owner, id)).isPresent();
    }
}
