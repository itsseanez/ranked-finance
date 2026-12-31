package com.rankedfinance.ranks;

import static org.assertj.core.api.Assertions.assertThat;

import com.rankedfinance.TestHousehold;
import com.rankedfinance.TestOwner;
import com.rankedfinance.TestcontainersConfiguration;
import com.rankedfinance.accounts.AccountKind;
import com.rankedfinance.accounts.AccountRepository;
import com.rankedfinance.accounts.NewManualAccount;
import com.rankedfinance.accounts.UpdateReminder;
import com.rankedfinance.categories.CategoryRepository;
import com.rankedfinance.categories.StarterData;
import com.rankedfinance.user.UserRepository;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jdbc.test.autoconfigure.JdbcTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;

@JdbcTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({
    TestcontainersConfiguration.class,
    RankFactsRepository.class,
    CategoryRepository.class,
    StarterData.class,
    AccountRepository.class,
    UserRepository.class,
    com.rankedfinance.common.HouseholdWriteLock.class
})
class RankFactsRepositoryTest {

    static final LocalDate FROM = LocalDate.of(2026, 9, 8);
    static final LocalDate TO = LocalDate.of(2026, 12, 6); // 90 days, both ends counted
    static final LocalDate DAY = LocalDate.of(2026, 11, 10);

    @Autowired RankFactsRepository facts;
    @Autowired CategoryRepository categories;
    @Autowired StarterData starterData;
    @Autowired AccountRepository accounts;
    @Autowired JdbcClient jdbc;

    UUID owner;
    UUID household;
    UUID checking;

    @BeforeEach
    void setUp() {
        starterData.load();
        owner = TestOwner.create(jdbc);
        household = TestOwner.householdOf(jdbc, owner);
        TestHousehold.enter(household);
        checking = account(AccountKind.CASH, "USD");
    }

    private UUID account(AccountKind kind, String currency) {
        return accounts.insertManual(
                household,
                owner,
                new NewManualAccount(
                        "Account",
                        null,
                        null,
                        kind,
                        currency,
                        kind == AccountKind.DEBT ? new BigDecimal("5.000") : null,
                        null,
                        UpdateReminder.MONTHLY));
    }

    private void contribution(UUID accountId, String amount) {
        jdbc.sql("update accounts set monthly_contribution = :c where id = :id")
                .param("c", new BigDecimal(amount))
                .param("id", accountId)
                .update();
    }

    private UUID add(
            UUID accountId,
            LocalDate date,
            String amount,
            String categoryKey,
            boolean pending,
            UUID householdId) {
        UUID id = UUID.randomUUID();
        UUID categoryId = categories.findByKey(categoryKey).orElseThrow().id();
        jdbc.sql(
                        """
                        insert into transactions (id, household_id, account_id,
                          provider_transaction_id, date, amount, currency, pending, description,
                          category_id)
                        values (:id, :h, :a, :p, :date, :amount, 'USD', :pending, 'x', :c)
                        """)
                .param("id", id)
                .param("h", householdId)
                .param("a", accountId)
                .param("p", id.toString())
                .param("date", date)
                .param("amount", new BigDecimal(amount))
                .param("pending", pending)
                .param("c", categoryId)
                .update();
        return id;
    }

    private UUID add(UUID accountId, String amount, String categoryKey) {
        return add(accountId, DAY, amount, categoryKey, false, household);
    }

    private void pair(UUID a, UUID b) {
        jdbc.sql("update transactions set transfer_pair_id = :p where id = :id")
                .param("p", b)
                .param("id", a)
                .update();
        jdbc.sql("update transactions set transfer_pair_id = :p where id = :id")
                .param("p", a)
                .param("id", b)
                .update();
    }

    private void markDuplicate(UUID accountId) {
        jdbc.sql("update accounts set possible_duplicate_of = :d where id = :id")
                .param("d", checking)
                .param("id", accountId)
                .update();
    }

    @Test
    void earliestTransactionIsThePostedOne() {
        add(checking, LocalDate.of(2026, 3, 2), "-1.00", "food.groceries", true, household);
        add(checking, LocalDate.of(2026, 5, 9), "-1.00", "food.groceries", false, household);
        add(checking, LocalDate.of(2026, 7, 9), "-1.00", "food.groceries", false, household);

        assertThat(facts.earliestTransaction(household)).contains(LocalDate.of(2026, 5, 9));
    }

    @Test
    void earliestTransactionIsEmptyWithNoTransactions() {
        assertThat(facts.earliestTransaction(household)).isEmpty();
    }

    @Test
    void investedCountsTransfersIntoInvestmentAccounts() {
        UUID brokerage = account(AccountKind.INVESTMENT, "USD");
        UUID out = add(checking, "-500.00", "transfer.investment");
        UUID in = add(brokerage, "500.00", "transfer.investment");
        pair(out, in);
        add(checking, "-200.00", "transfer.investment");
        add(checking, DAY, "-90.00", "transfer.investment", true, household);
        add(checking, "-70.00", "transfer.between_accounts");

        assertThat(invested(household, FROM, TO)).isEqualByComparingTo("700.00");
    }

    @Test
    void anEnteredContributionIsAddedToDetectedTransfersForThatAccount() {
        UUID k401 = account(AccountKind.RETIREMENT, "USD");
        contribution(k401, "600.00");
        UUID out = add(checking, "-500.00", "transfer.investment");
        UUID in = add(k401, "500.00", "transfer.investment");
        pair(out, in);

        // 30 days = 1.00 month: the 500 seen transfer plus the 600 entered
        assertThat(invested(household, TO.minusDays(29), TO)).isEqualByComparingTo("1100.00");
    }

    // Money leaving an investment account isn't new investing, even into another one.
    @Test
    void aMoveBetweenInvestmentAccountsIsNotInvesting() {
        UUID brokerage = account(AccountKind.INVESTMENT, "USD");
        UUID ira = account(AccountKind.RETIREMENT, "USD");
        UUID hsa = account(AccountKind.HSA, "USD");
        UUID out = add(brokerage, "-5000.00", "transfer.investment");
        UUID in = add(ira, "5000.00", "transfer.investment");
        pair(out, in);
        add(ira, "-700.00", "transfer.investment");
        add(hsa, "-80.00", "transfer.investment");
        add(checking, "-200.00", "transfer.investment"); // the one real contribution

        assertThat(invested(household, FROM, TO)).isEqualByComparingTo("200.00");
    }

    // Seen transfers always count, whether or not the account they went to has an entered
    // contribution; an account whose contribution doesn't count (closed, an open duplicate
    // question, another currency) adds nothing extra.
    @Test
    void aTransferCountsWhenThePairedAccountsContributionDoesNot() {
        UUID closed = account(AccountKind.RETIREMENT, "USD");
        contribution(closed, "600.00");
        jdbc.sql("update accounts set closed_on = :d where id = :id")
                .param("d", LocalDate.of(2026, 11, 30))
                .param("id", closed)
                .update();
        UUID duplicate = account(AccountKind.RETIREMENT, "USD");
        contribution(duplicate, "600.00");
        markDuplicate(duplicate);
        UUID cad = account(AccountKind.RETIREMENT, "CAD");
        contribution(cad, "600.00");
        pair(
                add(checking, "-100.00", "transfer.investment"),
                add(closed, "100.00", "transfer.investment"));
        pair(
                add(checking, "-20.00", "transfer.investment"),
                add(duplicate, "20.00", "transfer.investment"));
        pair(
                add(checking, "-3.00", "transfer.investment"),
                add(cad, "3.00", "transfer.investment"));

        assertThat(facts.monthlyContributions(household)).isEqualByComparingTo("0.00");
        assertThat(invested(household, FROM, TO)).isEqualByComparingTo("123.00");
    }

    @Test
    void investedIsKeptByDay() {
        add(checking, FROM, "1000.00", "income.paycheck", false, household);
        add(checking, DAY, "2000.00", "income.paycheck", false, household);
        add(checking, DAY, "500.00", "income.paycheck", false, household);
        add(checking, TO, "-300.00", "transfer.investment", false, household);
        add(checking, TO.plusDays(1), "9.00", "income.paycheck", false, household);
        add(checking, TO.plusDays(1), "-9.00", "transfer.investment", false, household);

        assertThat(facts.investedByDay(household, FROM, TO))
                .containsExactly(Map.entry(TO, new BigDecimal("300.00")));
    }

    @Test
    void uncountedAccountsContributeNothing() {
        UUID duplicate = account(AccountKind.INVESTMENT, "USD");
        contribution(duplicate, "100.00");
        markDuplicate(duplicate);
        UUID cad = account(AccountKind.INVESTMENT, "CAD");
        contribution(cad, "100.00");
        UUID closed = account(AccountKind.HSA, "USD");
        contribution(closed, "100.00");
        jdbc.sql("update accounts set closed_on = :d where id = :id")
                .param("d", LocalDate.of(2026, 10, 1))
                .param("id", closed)
                .update();
        UUID dupChecking = account(AccountKind.CASH, "USD");
        markDuplicate(dupChecking);
        UUID cadChecking = account(AccountKind.CASH, "CAD");
        add(dupChecking, "-300.00", "transfer.investment");
        add(cadChecking, "-300.00", "transfer.investment");
        add(dupChecking, "2000.00", "income.paycheck");
        add(cadChecking, "2000.00", "income.paycheck");
        add(
                checking,
                LocalDate.of(2026, 11, 20),
                "-300.00",
                "transfer.investment",
                false,
                household);
        jdbc.sql("update accounts set closed_on = :d where id = :id")
                .param("d", LocalDate.of(2026, 11, 15))
                .param("id", checking)
                .update();

        assertThat(invested(household, FROM, TO)).isEqualByComparingTo("0.00");
        assertThat(facts.earliestTransaction(household)).isEmpty();
    }

    @Test
    void anotherHouseholdsRowsNeverCount() {
        UUID other = UUID.randomUUID();
        UUID k401 = account(AccountKind.RETIREMENT, "USD");
        contribution(k401, "600.00");
        add(checking, "3000.00", "income.paycheck");

        assertThat(invested(other, FROM, TO)).isEqualByComparingTo("0.00");
        assertThat(facts.earliestTransaction(other)).isEmpty();
        assertThat(facts.balancesByDay(other, FROM, TO)).isEmpty();
    }

    // A private account counts in no household total: not its transactions, its entered
    // contribution, its balances, or whether its bank needs reconnecting.
    @Test
    void privateAccountsCountForNothing() {
        UUID secret = account(AccountKind.CASH, "USD");
        UUID secretIra = account(AccountKind.RETIREMENT, "USD");
        contribution(secretIra, "600.00");
        add(secret, LocalDate.of(2026, 3, 2), "-400.00", "transfer.investment", false, household);
        snapshot(secret, TO, "9999.00");
        UUID secretLinked = linked("needs_reconnect", daysAgo(1), daysAgo(30));
        makePrivate(secret);
        makePrivate(secretIra);
        makePrivate(secretLinked);
        add(checking, DAY, "-50.00", "transfer.investment", false, household);
        snapshot(checking, TO, "100.00");

        assertThat(facts.earliestTransaction(household)).contains(DAY);
        assertThat(facts.investedByDay(household, LocalDate.of(2026, 1, 1), TO))
                .containsExactly(Map.entry(DAY, new BigDecimal("50.00")));
        assertThat(facts.monthlyContributions(household)).isEqualByComparingTo("0.00");
        assertThat(facts.balancesByDay(household, TO, TO))
                .containsExactly(Map.entry(TO, Map.of(checking, new BigDecimal("100.00"))));
        assertThat(facts.staleAccountIds(household, CUTOFF)).isEmpty();
    }

    private void makePrivate(UUID accountId) {
        jdbc.sql("update accounts set visibility = 'private' where id = :id")
                .param("id", accountId)
                .update();
    }

    @Test
    void balancesByDayReadsEachAccountsSnapshotOnEachDayOfTheRange() {
        UUID brokerage = account(AccountKind.INVESTMENT, "USD");
        snapshot(checking, TO, "1200.50");
        snapshot(brokerage, TO, "9000.00");
        snapshot(brokerage, TO.minusDays(1), "8000.00");
        snapshot(brokerage, TO.minusDays(2), "7000.00"); // before the range
        snapshot(brokerage, TO.plusDays(1), "9500.00"); // after it

        assertThat(facts.balancesByDay(household, TO.minusDays(1), TO))
                .containsOnlyKeys(TO.minusDays(1), TO)
                .containsEntry(TO.minusDays(1), Map.of(brokerage, new BigDecimal("8000.00")))
                .containsEntry(
                        TO,
                        Map.of(
                                checking,
                                new BigDecimal("1200.50"),
                                brokerage,
                                new BigDecimal("9000.00")));
    }

    @Test
    void balancesOnDatesReadsOnlyThoseDaysOfSharedAccounts() {
        UUID secret = account(AccountKind.CASH, "USD");
        makePrivate(secret);
        LocalDate first = TO.minusDays(300);
        for (LocalDate day : new LocalDate[] {first, first.plusDays(1), TO}) {
            snapshot(checking, day, "100.00");
            snapshot(secret, day, "9999.00");
        }

        assertThat(facts.balancesOnDates(household, List.of(first, TO, TO.minusDays(9))))
                .containsOnly(
                        Map.entry(first, Map.of(checking, new BigDecimal("100.00"))),
                        Map.entry(TO, Map.of(checking, new BigDecimal("100.00"))));
        assertThat(facts.balancesOnDates(household, List.of())).isEmpty();
        assertThat(facts.balancesOnDates(UUID.randomUUID(), List.of(TO))).isEmpty();
    }

    /** Seen transfers in [from, to] plus the entered contributions for that many days. */
    private BigDecimal invested(UUID householdId, LocalDate from, LocalDate to) {
        int days = (int) ChronoUnit.DAYS.between(from, to) + 1;
        return facts.investedByDay(householdId, from, to).values().stream()
                .reduce(BigDecimal.ZERO, BigDecimal::add)
                .add(
                        facts.monthlyContributions(householdId)
                                .multiply(
                                        BigDecimal.valueOf(days)
                                                .divide(
                                                        BigDecimal.valueOf(30),
                                                        2,
                                                        RoundingMode.HALF_UP))
                                .setScale(2, RoundingMode.HALF_UP));
    }

    private void snapshot(UUID accountId, LocalDate date, String balance) {
        jdbc.sql(
                        """
                        insert into balance_snapshots (account_id, household_id, date, balance)
                        values (:a, :h, :d, :b)
                        """)
                .param("a", accountId)
                .param("h", household)
                .param("d", date)
                .param("b", new BigDecimal(balance))
                .update();
    }

    // --- stale linked accounts ---

    static final Instant NOW = Instant.parse("2026-12-06T20:00:00Z");
    static final Instant CUTOFF = NOW.minus(Duration.ofDays(7));

    /** A linked account on a new connection; returns the account id. */
    private UUID linked(
            UUID userId, String status, Instant lastSuccess, Instant createdAt, String source) {
        UUID connection = UUID.randomUUID();
        jdbc.sql(
                        """
                        insert into connections (id, household_id, linked_by_user_id, provider,
                          encrypted_credential, status, last_successful_update, created_at)
                        values (:id, (select current_household_id from users where id = :u), :u,
                          'plaid', :cred, :status, :last, :created)
                        """)
                .param("id", connection)
                .param("u", userId)
                .param("cred", new byte[] {1})
                .param("status", status)
                .param("last", lastSuccess == null ? null : java.sql.Timestamp.from(lastSuccess))
                .param("created", java.sql.Timestamp.from(createdAt))
                .update();
        UUID account = account(AccountKind.CASH, "USD");
        jdbc.sql(
                        """
                        update accounts set source = :source, connection_id = :c,
                          provider_account_id = :p where id = :id
                        """)
                .param("source", source)
                .param("c", connection)
                .param("p", account.toString())
                .param("id", account)
                .update();
        return account;
    }

    private UUID linked(String status, Instant lastSuccess, Instant createdAt) {
        return linked(owner, status, lastSuccess, createdAt, "provider");
    }

    private static Instant daysAgo(int days) {
        return NOW.minus(Duration.ofDays(days));
    }

    @Test
    void needsReconnectIsStale() {
        UUID account = linked("needs_reconnect", daysAgo(1), daysAgo(30));

        assertThat(facts.staleAccountIds(household, CUTOFF)).containsExactly(account);
    }

    @Test
    void revokedIsStale() {
        UUID account = linked("revoked", daysAgo(1), daysAgo(30));

        assertThat(facts.staleAccountIds(household, CUTOFF)).containsExactly(account);
    }

    @Test
    void syncedEightDaysAgoIsStale() {
        UUID account = linked("active", daysAgo(8), daysAgo(30));

        assertThat(facts.staleAccountIds(household, CUTOFF)).containsExactly(account);
    }

    @Test
    void syncedSixDaysAgoIsFresh() {
        linked("active", daysAgo(6), daysAgo(30));

        assertThat(facts.staleAccountIds(household, CUTOFF)).isEmpty();
    }

    @Test
    void newConnectionIsFreshForSevenDays() {
        UUID fresh = linked("active", null, daysAgo(6));
        UUID old = linked("active", null, daysAgo(8));

        assertThat(facts.staleAccountIds(household, CUTOFF))
                .containsExactly(old)
                .doesNotContain(fresh);
    }

    @Test
    void manualAccountIsNeverStale() {
        // checking is manual and has no connection; an imported one is not linked either.
        linked(owner, "active", daysAgo(30), daysAgo(30), "import");

        assertThat(facts.staleAccountIds(household, CUTOFF)).isEmpty();
    }

    @Test
    void closedAccountIsNotStale() {
        UUID account = linked("needs_reconnect", daysAgo(1), daysAgo(30));
        jdbc.sql("update accounts set closed_on = :d where id = :id")
                .param("d", LocalDate.of(2026, 11, 1))
                .param("id", account)
                .update();

        assertThat(facts.staleAccountIds(household, CUTOFF)).isEmpty();
    }

    @Test
    void possibleDuplicateIsNotStale() {
        UUID account = linked("needs_reconnect", daysAgo(1), daysAgo(30));
        markDuplicate(account);

        assertThat(facts.staleAccountIds(household, CUTOFF)).isEmpty();
    }

    @Test
    void removedConnectionIsNotStale() {
        linked("removed", daysAgo(30), daysAgo(60));

        assertThat(facts.staleAccountIds(household, CUTOFF)).isEmpty();
    }

    @Test
    void otherHouseholdsConnectionsAreIgnored() {
        linked("needs_reconnect", daysAgo(1), daysAgo(30));

        assertThat(facts.staleAccountIds(UUID.randomUUID(), CUTOFF)).isEqualTo(Set.of());
    }
}
