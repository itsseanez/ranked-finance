package com.rankedfinance.accounts;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.rankedfinance.FixedClock;
import com.rankedfinance.TestDatabase;
import com.rankedfinance.TestOwner;
import com.rankedfinance.TestcontainersConfiguration;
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
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;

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

    UUID owner;

    @BeforeEach
    void createOwner() {
        owner = TestOwner.create(users);
        jdbc.sql("update users set time_zone = 'America/Los_Angeles' where id = :id")
                .param("id", owner)
                .update();
    }

    @AfterEach
    void deleteEverything() {
        TestDatabase.deleteAllRows(jdbc);
    }

    private UUID manual(String name) {
        return accounts.insertManual(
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
                        insert into transactions (id, user_id, account_id, provider_transaction_id,
                          date, amount, currency, pending, description)
                        values (:id, :u, :a, :p, :date, :amount, 'USD', false, 'x')
                        """)
                .param("id", id)
                .param("u", owner)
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
        return netWorth.history(owner, NetWorthRange.THIRTY_DAYS).points().stream()
                .filter(p -> p.date().equals(day))
                .map(NetWorthPoint::value)
                .findFirst()
                .orElseThrow();
    }

    @Test
    void aManualAccountWithHistoryIsDeleted() {
        UUID kept = manual("Kept");
        accounts.upsertSnapshot(owner, kept, LocalDate.of(2026, 11, 1), new BigDecimal("100.00"));
        UUID gone = manual("Gone");
        accounts.upsertSnapshot(owner, gone, LocalDate.of(2026, 11, 1), new BigDecimal("50.00"));
        accounts.upsertSnapshot(owner, gone, LocalDate.of(2026, 11, 20), new BigDecimal("250.00"));
        transaction(gone, LocalDate.of(2026, 11, 5), "-12.00");
        transaction(gone, LocalDate.of(2026, 10, 5), "-8.00");
        // History has a point on each day with snapshots, ending with today's live total.
        LocalDate day = LocalDate.of(2026, 11, 1);
        assertThat(historyOn(day)).isEqualTo("150.00");
        assertThat(historyOn(TODAY)).isEqualTo("350.00");

        service.delete(owner, gone);

        assertThat(accounts.findById(owner, gone)).isEmpty();
        assertThat(count("balance_snapshots", gone)).isZero();
        assertThat(count("transactions", gone)).isZero();
        assertThat(historyOn(day)).isEqualTo("100.00");
        assertThat(historyOn(TODAY)).isEqualTo("100.00");
    }

    @Test
    void aLinkedAccountIsDeletedAndTombstoned() {
        UUID connectionId =
                connections.insert(owner, "plaid", "item-1", "ins_1", "Bank", new byte[] {1});
        UUID id = linked(connectionId, "acc-1", null);
        accounts.setClosedOn(owner, id, LocalDate.of(2026, 11, 2));

        service.delete(owner, id);

        assertThat(accounts.findById(owner, id)).isEmpty();
        assertThat(accounts.isTombstoned(owner, connectionId, "acc-1")).isTrue();
        // The connection stays: it still counts toward the provider's limit.
        assertThat(connections.findById(owner, connectionId)).isPresent();
    }

    @Test
    void aManualAccountLeavesNoTombstone() {
        UUID id = manual("Cash");

        service.delete(owner, id);

        assertThat(
                        jdbc.sql("select count(*) from deleted_provider_accounts")
                                .query(Integer.class)
                                .single())
                .isZero();
    }

    @Test
    void aGoalLinkedToTheAccountBecomesUnlinked() {
        UUID id = manual("Savings");
        UUID goal = plan.insertGoal(owner, "Trip", new BigDecimal("500.00"), null, id, null);

        service.delete(owner, id);

        assertThat(plan.goal(owner, goal).orElseThrow().accountId()).isNull();
    }

    @Test
    void aPossibleDuplicateOfTheAccountIsNoLongerAsked() {
        UUID handTyped = manual("Hand typed");
        UUID connectionId =
                connections.insert(owner, "plaid", "item-1", "ins_1", "Bank", new byte[] {1});
        UUID duplicate = linked(connectionId, "acc-1", handTyped);
        assertThat(accounts.findById(owner, duplicate).orElseThrow().possibleDuplicateOf())
                .isEqualTo(handTyped);

        service.delete(owner, handTyped);

        assertThat(accounts.findById(owner, duplicate).orElseThrow().possibleDuplicateOf())
                .isNull();
    }

    @Test
    void aPropertysLinkedLoanBecomesUnlinked() {
        UUID home =
                accounts.insertManual(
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
        accounts.setLinkedLoan(owner, home, loan);

        service.delete(owner, loan);

        assertThat(accounts.findById(owner, home).orElseThrow().linkedLoanId()).isNull();
    }

    @Test
    void rankHistoryIsUnchanged() {
        UUID id = manual("Savings");
        accounts.upsertSnapshot(owner, id, LocalDate.of(2026, 1, 1), new BigDecimal("5000.00"));
        jdbc.sql(
                        """
                        insert into rank_history (id, user_id, date, rank, kind)
                        values (gen_random_uuid(), :u, '2026-01-01', null, 'started'),
                               (gen_random_uuid(), :u, '2026-03-01', 'bronze', 'earned')
                        """)
                .param("u", owner)
                .update();
        List<Map<String, Object>> before = pastRankHistory();

        service.delete(owner, id);

        assertThat(pastRankHistory()).isEqualTo(before).hasSize(2);
    }

    private List<Map<String, Object>> pastRankHistory() {
        return jdbc.sql(
                        """
                        select id, date, rank, kind, comeback from rank_history
                        where user_id = :u and date < :today order by date
                        """)
                .param("u", owner)
                .param("today", TODAY)
                .query()
                .listOfRows();
    }

    @Test
    void anotherUsersAccountIsNotFound() {
        UUID id = manual("Theirs");

        assertThatThrownBy(() -> service.delete(UUID.randomUUID(), id))
                .isInstanceOfSatisfying(
                        ApiException.class,
                        e -> assertThat(e.code()).isEqualTo(ErrorCode.NOT_FOUND));
        assertThat(accounts.findById(owner, id)).isPresent();
    }
}
