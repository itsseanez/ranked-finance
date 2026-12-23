package com.rankedfinance.networth;

import static org.assertj.core.api.Assertions.assertThat;

import com.rankedfinance.TestDatabase;
import com.rankedfinance.TestHousehold;
import com.rankedfinance.TestOwner;
import com.rankedfinance.TestcontainersConfiguration;
import com.rankedfinance.accounts.AccountKind;
import com.rankedfinance.accounts.AccountRepository;
import com.rankedfinance.accounts.NewManualAccount;
import com.rankedfinance.accounts.UpdateReminder;
import com.rankedfinance.common.HouseholdWriteLock;
import com.rankedfinance.sync.TransactionsChanged;
import com.rankedfinance.user.UserRepository;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jdbc.test.autoconfigure.JdbcTest;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/** The listener runs before commit, so the test runs outside a test-managed transaction. */
@JdbcTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@Import({
    HouseholdWriteLock.class,
    TestcontainersConfiguration.class,
    DerivedHistory.class,
    DerivedHistoryListener.class,
    com.rankedfinance.common.HouseholdSwitch.class,
    AccountRepository.class,
    UserRepository.class
})
class DerivedHistoryTest {

    static LocalDate dec(int day) {
        return LocalDate.of(2026, 12, day);
    }

    @Autowired DerivedHistory history;
    @Autowired AccountRepository accounts;
    @Autowired JdbcClient jdbc;
    @Autowired ApplicationEventPublisher publisher;
    @Autowired PlatformTransactionManager transactionManager;

    UUID owner;

    @BeforeEach
    void setUp() {
        TestDatabase.deleteAllRows(jdbc);
        owner = TestOwner.create(jdbc);
        TestHousehold.enter(TestOwner.householdOf(jdbc, owner));
    }

    @AfterEach
    void cleanUp() {
        TestDatabase.deleteAllRows(jdbc);
    }

    private UUID account(AccountKind kind) {
        return accounts.insertManual(
                TestOwner.householdOf(jdbc, owner),
                owner,
                new NewManualAccount(
                        "Account",
                        null,
                        null,
                        kind,
                        "USD",
                        kind == AccountKind.DEBT ? new BigDecimal("19.99") : null,
                        null,
                        UpdateReminder.MONTHLY));
    }

    private void snap(UUID accountId, LocalDate date, String balance) {
        accounts.upsertSnapshot(
                TestOwner.householdOf(jdbc, owner), accountId, date, new BigDecimal(balance));
    }

    private UUID tx(UUID accountId, LocalDate date, String amount, boolean pending, UUID parent) {
        UUID id = UUID.randomUUID();
        jdbc.sql(
                        """
                        insert into transactions (id, household_id, account_id, provider_transaction_id,
                          date, amount, currency, pending, description, parent_transaction_id)
                        values (:id, (select household_id from accounts where id = :a), :a, :p, :date, :amount, 'USD', :pending, 'x', :parent)
                        """)
                .param("id", id)
                .param("a", accountId)
                .param("p", id.toString())
                .param("date", date)
                .param("amount", new BigDecimal(amount))
                .param("pending", pending)
                .param("parent", parent)
                .update();
        return id;
    }

    private UUID tx(UUID accountId, LocalDate date, String amount) {
        return tx(accountId, date, amount, false, null);
    }

    private Map<LocalDate, String> derivedRows(UUID accountId) {
        return rows(accountId, true);
    }

    private Map<LocalDate, String> rows(UUID accountId, boolean derived) {
        Map<LocalDate, String> out = new LinkedHashMap<>();
        jdbc.sql(
                        "select date, balance from balance_snapshots"
                                + " where account_id = :id and derived = :derived order by date")
                .param("id", accountId)
                .param("derived", derived)
                .query(
                        (rs, i) -> {
                            out.put(rs.getDate("date").toLocalDate(), rs.getString("balance"));
                            return null;
                        })
                .list();
        return out;
    }

    private void publishInTransaction(UUID... ids) {
        new TransactionTemplate(transactionManager)
                .executeWithoutResult(
                        status ->
                                publisher.publishEvent(
                                        new TransactionsChanged(
                                                TestOwner.householdOf(jdbc, owner),
                                                Set.of(ids),
                                                Set.of(YearMonth.of(2026, 10)))));
    }

    @Test
    void cashBalancesAreWorkedBackFromTransactions() {
        UUID a = account(AccountKind.CASH);
        snap(a, dec(10), "1000.00");
        tx(a, dec(8), "-200.00");
        tx(a, dec(9), "50.00");
        tx(a, dec(10), "-30.00");
        tx(a, dec(9), "-999.00", true, null);

        int written = rebuild(a);

        assertThat(written).isEqualTo(2);
        assertThat(derivedRows(a))
                .containsExactly(Map.entry(dec(8), "980.00"), Map.entry(dec(9), "1030.00"));
    }

    @Test
    void debtBalancesMoveTheOtherWay() {
        UUID a = account(AccountKind.DEBT);
        snap(a, dec(10), "500.00");
        tx(a, dec(10), "-40.00");
        tx(a, dec(8), "-10.00");

        rebuild(a);

        assertThat(derivedRows(a))
                .containsExactly(Map.entry(dec(8), "460.00"), Map.entry(dec(9), "460.00"));
    }

    @Test
    void splitLinesAreNotCountedTwice() {
        UUID a = account(AccountKind.CASH);
        snap(a, dec(10), "1000.00");
        tx(a, dec(8), "-1.00");
        UUID parent = tx(a, dec(10), "-100.00");
        tx(a, dec(10), "-60.00", false, parent);
        tx(a, dec(10), "-40.00", false, parent);

        rebuild(a);

        assertThat(derivedRows(a))
                .containsExactly(Map.entry(dec(8), "1100.00"), Map.entry(dec(9), "1100.00"));
    }

    @Test
    void investmentsGetNoDerivedHistory() {
        UUID a = account(AccountKind.INVESTMENT);
        snap(a, dec(10), "1000.00");
        tx(a, dec(8), "-200.00");

        assertThat(rebuild(a)).isZero();
        assertThat(derivedRows(a)).isEmpty();
    }

    @Test
    void nothingIsWrittenWithoutEarlierTransactionsOrASnapshot() {
        UUID noTx = account(AccountKind.CASH);
        snap(noTx, dec(10), "5.00");
        tx(noTx, dec(10), "-1.00");
        UUID noSnapshot = account(AccountKind.CASH);
        tx(noSnapshot, dec(8), "-1.00");

        assertThat(rebuild(noTx)).isZero();
        assertThat(rebuild(noSnapshot)).isZero();
    }

    // A filled row only carries a balance forward, so it can't be where history is worked back
    // from.
    @Test
    void theAnchorIsTheFirstRealRowNotAFilledOne() {
        UUID a = account(AccountKind.CASH);
        jdbc.sql(
                        "insert into balance_snapshots (account_id, household_id, date, balance, filled)"
                                + " values (:id, (select household_id from accounts where id = :id), :date, 1.00, true)")
                .param("id", a)
                .param("date", dec(5))
                .update();
        snap(a, dec(10), "1000.00");
        tx(a, dec(8), "-200.00");

        rebuild(a);

        assertThat(derivedRows(a))
                .containsExactly(Map.entry(dec(8), "1000.00"), Map.entry(dec(9), "1000.00"));
    }

    @Test
    void lateTransactionRecomputesDerivedDaysOnly() {
        UUID a = account(AccountKind.CASH);
        LocalDate anchor = LocalDate.of(2026, 12, 20);
        snap(a, anchor, "1000.00");
        snap(a, dec(22), "900.00");
        tx(a, dec(15), "-100.00");
        rebuild(a);
        assertThat(derivedRows(a)).hasSize(5).containsKey(dec(15));
        Map<LocalDate, String> realBefore = rows(a, false);

        UUID late = tx(a, LocalDate.of(2026, 10, 20), "-25.00");
        publishInTransaction(late);

        Map<LocalDate, String> derived = derivedRows(a);
        assertThat(derived.keySet()).first().isEqualTo(LocalDate.of(2026, 10, 20));
        assertThat(derived).hasSize(61);
        assertThat(derived.get(LocalDate.of(2026, 10, 20))).isEqualTo("1100.00");
        assertThat(derived.get(dec(14))).isEqualTo("1100.00");
        assertThat(derived.get(dec(15))).isEqualTo("1000.00");
        assertThat(derived.get(dec(19))).isEqualTo("1000.00");
        assertThat(rows(a, false)).isEqualTo(realBefore);
    }

    @Test
    void recentChangesDontRebuild() {
        UUID a = account(AccountKind.CASH);
        snap(a, dec(10), "1000.00");
        tx(a, dec(8), "-200.00");
        rebuild(a);
        Map<LocalDate, String> before = derivedRows(a);
        // A transaction in a month after the anchor month (January).
        UUID recent = tx(a, LocalDate.of(2027, 1, 5), "-5.00");
        tx(a, dec(5), "-500.00");

        new TransactionTemplate(transactionManager)
                .executeWithoutResult(
                        status ->
                                publisher.publishEvent(
                                        new TransactionsChanged(
                                                TestOwner.householdOf(jdbc, owner),
                                                Set.of(recent),
                                                Set.of(YearMonth.of(2027, 1)))));

        assertThat(derivedRows(a)).isEqualTo(before);
    }

    @Test
    void backfillBuildsHistoryOnlyWhereNoneExists() {
        UUID needs = account(AccountKind.CASH);
        snap(needs, dec(10), "1000.00");
        tx(needs, dec(9), "-10.00");
        tx(needs, dec(10), "-10.00");
        UUID done = account(AccountKind.CASH);
        snap(done, dec(10), "1000.00");
        tx(done, dec(9), "-10.00");
        tx(done, dec(10), "-10.00");
        rebuild(done);
        jdbc.sql("update balance_snapshots set balance = 1.00 where account_id = :id and derived")
                .param("id", done)
                .update();

        history.backfill();

        assertThat(derivedRows(needs)).containsExactly(Map.entry(dec(9), "1010.00"));
        assertThat(derivedRows(done)).containsExactly(Map.entry(dec(9), "1.00"));
    }

    private int rebuild(UUID accountId) {
        Integer n =
                new TransactionTemplate(transactionManager)
                        .execute(
                                status ->
                                        history.rebuild(
                                                TestOwner.householdOf(jdbc, owner), accountId));
        return n == null ? 0 : n;
    }
}
