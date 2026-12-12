package com.rankedfinance.ranks;

import static org.assertj.core.api.Assertions.assertThat;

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
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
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
    com.rankedfinance.common.UserWriteLock.class
})
class RankFactsRepositoryTest {

    static final LocalDate FROM = LocalDate.of(2026, 9, 8);
    static final LocalDate TO = LocalDate.of(2026, 12, 6); // 90 days, both ends counted
    static final LocalDate DAY = LocalDate.of(2026, 11, 10);

    @Autowired RankFactsRepository facts;
    @Autowired CategoryRepository categories;
    @Autowired StarterData starterData;
    @Autowired AccountRepository accounts;
    @Autowired UserRepository users;
    @Autowired JdbcClient jdbc;

    UUID owner;
    UUID checking;

    @BeforeEach
    void setUp() {
        starterData.load();
        owner = TestOwner.create(users);
        checking = account(AccountKind.CASH, "USD");
    }

    private UUID account(AccountKind kind, String currency) {
        return accounts.insertManual(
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
            UUID userId) {
        UUID id = UUID.randomUUID();
        UUID categoryId = categories.findByKey(categoryKey).orElseThrow().id();
        jdbc.sql(
                        """
                        insert into transactions (id, user_id, account_id, provider_transaction_id,
                          date, amount, currency, pending, description, category_id)
                        values (:id, :u, :a, :p, :date, :amount, 'USD', :pending, 'x', :c)
                        """)
                .param("id", id)
                .param("u", userId)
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
        return add(accountId, DAY, amount, categoryKey, false, owner);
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
        add(checking, LocalDate.of(2026, 3, 2), "-1.00", "food.groceries", true, owner);
        add(checking, LocalDate.of(2026, 5, 9), "-1.00", "food.groceries", false, owner);
        add(checking, LocalDate.of(2026, 7, 9), "-1.00", "food.groceries", false, owner);

        assertThat(facts.earliestTransaction(owner)).contains(LocalDate.of(2026, 5, 9));
    }

    @Test
    void earliestTransactionIsEmptyWithNoTransactions() {
        assertThat(facts.earliestTransaction(owner)).isEmpty();
    }

    @Test
    void incomeLeavesOutInterestDividendsAndRefunds() {
        add(checking, "3000.00", "income.paycheck");
        add(checking, "20.00", "income.interest");
        add(checking, "30.00", "income.dividends");
        add(checking, "400.00", "income.tax_refund");
        add(checking, "-50.00", "food.groceries");
        add(checking, LocalDate.of(2026, 9, 7), "999.00", "income.paycheck", false, owner);

        assertThat(income(owner, FROM, TO)).isEqualByComparingTo("3000.00");
    }

    @Test
    void incomeCountsSplitLinesNotTheParent() {
        UUID parent = add(checking, "1000.00", "income.paycheck");
        UUID line = add(checking, "600.00", "income.paycheck");
        jdbc.sql("update transactions set parent_transaction_id = :p where id = :id")
                .param("p", parent)
                .param("id", line)
                .update();

        assertThat(income(owner, FROM, TO)).isEqualByComparingTo("600.00");
    }

    @Test
    void pendingIncomeDoesNotCount() {
        add(checking, "3000.00", "income.paycheck");
        add(checking, DAY, "500.00", "income.paycheck", true, owner);

        assertThat(income(owner, FROM, TO)).isEqualByComparingTo("3000.00");
    }

    @Test
    void investedCountsTransfersIntoInvestmentAccounts() {
        UUID brokerage = account(AccountKind.INVESTMENT, "USD");
        UUID out = add(checking, "-500.00", "transfer.investment");
        UUID in = add(brokerage, "500.00", "transfer.investment");
        pair(out, in);
        add(checking, "-200.00", "transfer.investment");
        add(checking, DAY, "-90.00", "transfer.investment", true, owner);
        add(checking, "-70.00", "transfer.between_accounts");

        assertThat(invested(owner, FROM, TO)).isEqualByComparingTo("700.00");
    }

    @Test
    void anEnteredContributionIsAddedToDetectedTransfersForThatAccount() {
        UUID k401 = account(AccountKind.RETIREMENT, "USD");
        contribution(k401, "600.00");
        UUID out = add(checking, "-500.00", "transfer.investment");
        UUID in = add(k401, "500.00", "transfer.investment");
        pair(out, in);

        // 30 days = 1.00 month: the 500 seen transfer plus the 600 entered
        assertThat(invested(owner, TO.minusDays(29), TO)).isEqualByComparingTo("1100.00");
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

        assertThat(invested(owner, FROM, TO)).isEqualByComparingTo("200.00");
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

        assertThat(facts.monthlyContributions(owner)).isEqualByComparingTo("0.00");
        assertThat(invested(owner, FROM, TO)).isEqualByComparingTo("123.00");
    }

    @Test
    void aPartialWindowScalesTheContributionByThirtyDays() {
        UUID k401 = account(AccountKind.RETIREMENT, "USD");
        contribution(k401, "600.00");

        // 45 days = 1.50 months
        assertThat(invested(owner, TO.minusDays(44), TO)).isEqualByComparingTo("900.00");
    }

    @Test
    void incomeAndInvestedAreKeptByDay() {
        add(checking, FROM, "1000.00", "income.paycheck", false, owner);
        add(checking, DAY, "2000.00", "income.paycheck", false, owner);
        add(checking, DAY, "500.00", "income.paycheck", false, owner);
        add(checking, TO, "-300.00", "transfer.investment", false, owner);
        add(checking, TO.plusDays(1), "9.00", "income.paycheck", false, owner);
        add(checking, TO.plusDays(1), "-9.00", "transfer.investment", false, owner);

        assertThat(facts.incomeByDay(owner, FROM, TO))
                .containsExactly(
                        Map.entry(FROM, new BigDecimal("1000.00")),
                        Map.entry(DAY, new BigDecimal("2500.00")));
        assertThat(facts.investedByDay(owner, FROM, TO))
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
        add(checking, LocalDate.of(2026, 11, 20), "-300.00", "transfer.investment", false, owner);
        jdbc.sql("update accounts set closed_on = :d where id = :id")
                .param("d", LocalDate.of(2026, 11, 15))
                .param("id", checking)
                .update();

        assertThat(invested(owner, FROM, TO)).isEqualByComparingTo("0.00");
        assertThat(income(owner, FROM, TO)).isEqualByComparingTo("0.00");
        assertThat(facts.earliestTransaction(owner)).isEmpty();
    }

    @Test
    void anotherUsersRowsNeverCount() {
        UUID other = UUID.randomUUID();
        UUID k401 = account(AccountKind.RETIREMENT, "USD");
        contribution(k401, "600.00");
        add(checking, "3000.00", "income.paycheck");

        assertThat(income(other, FROM, TO)).isEqualByComparingTo("0.00");
        assertThat(invested(other, FROM, TO)).isEqualByComparingTo("0.00");
        assertThat(facts.earliestTransaction(other)).isEmpty();
        assertThat(facts.balancesByDay(other, FROM, TO)).isEmpty();
    }

    @Test
    void balancesByDayReadsEachAccountsSnapshotOnEachDayOfTheRange() {
        UUID brokerage = account(AccountKind.INVESTMENT, "USD");
        snapshot(checking, TO, "1200.50");
        snapshot(brokerage, TO, "9000.00");
        snapshot(brokerage, TO.minusDays(1), "8000.00");
        snapshot(brokerage, TO.minusDays(2), "7000.00"); // before the range
        snapshot(brokerage, TO.plusDays(1), "9500.00"); // after it

        assertThat(facts.balancesByDay(owner, TO.minusDays(1), TO))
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

    /** The window total the rank rules read: every day's income in [from, to]. */
    private BigDecimal income(UUID userId, LocalDate from, LocalDate to) {
        return facts.incomeByDay(userId, from, to).values().stream()
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    /** Seen transfers in [from, to] plus the entered contributions for that many days. */
    private BigDecimal invested(UUID userId, LocalDate from, LocalDate to) {
        int days = (int) ChronoUnit.DAYS.between(from, to) + 1;
        return facts.investedByDay(userId, from, to).values().stream()
                .reduce(BigDecimal.ZERO, BigDecimal::add)
                .add(RankFactsService.entered(facts.monthlyContributions(userId), days));
    }

    private void snapshot(UUID accountId, LocalDate date, String balance) {
        jdbc.sql(
                        """
                        insert into balance_snapshots (account_id, user_id, date, balance)
                        values (:a, :u, :d, :b)
                        """)
                .param("a", accountId)
                .param("u", owner)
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
                        insert into connections (id, user_id, provider, encrypted_credential, status,
                          last_successful_update, created_at)
                        values (:id, :u, 'plaid', :cred, :status, :last, :created)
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

        assertThat(facts.staleAccountIds(owner, CUTOFF)).containsExactly(account);
    }

    @Test
    void revokedIsStale() {
        UUID account = linked("revoked", daysAgo(1), daysAgo(30));

        assertThat(facts.staleAccountIds(owner, CUTOFF)).containsExactly(account);
    }

    @Test
    void syncedEightDaysAgoIsStale() {
        UUID account = linked("active", daysAgo(8), daysAgo(30));

        assertThat(facts.staleAccountIds(owner, CUTOFF)).containsExactly(account);
    }

    @Test
    void syncedSixDaysAgoIsFresh() {
        linked("active", daysAgo(6), daysAgo(30));

        assertThat(facts.staleAccountIds(owner, CUTOFF)).isEmpty();
    }

    @Test
    void newConnectionIsFreshForSevenDays() {
        UUID fresh = linked("active", null, daysAgo(6));
        UUID old = linked("active", null, daysAgo(8));

        assertThat(facts.staleAccountIds(owner, CUTOFF)).containsExactly(old).doesNotContain(fresh);
    }

    @Test
    void manualAccountIsNeverStale() {
        // checking is manual and has no connection; an imported one is not linked either.
        linked(owner, "active", daysAgo(30), daysAgo(30), "import");

        assertThat(facts.staleAccountIds(owner, CUTOFF)).isEmpty();
    }

    @Test
    void closedAccountIsNotStale() {
        UUID account = linked("needs_reconnect", daysAgo(1), daysAgo(30));
        jdbc.sql("update accounts set closed_on = :d where id = :id")
                .param("d", LocalDate.of(2026, 11, 1))
                .param("id", account)
                .update();

        assertThat(facts.staleAccountIds(owner, CUTOFF)).isEmpty();
    }

    @Test
    void possibleDuplicateIsNotStale() {
        UUID account = linked("needs_reconnect", daysAgo(1), daysAgo(30));
        markDuplicate(account);

        assertThat(facts.staleAccountIds(owner, CUTOFF)).isEmpty();
    }

    @Test
    void removedConnectionIsNotStale() {
        linked("removed", daysAgo(30), daysAgo(60));

        assertThat(facts.staleAccountIds(owner, CUTOFF)).isEmpty();
    }

    @Test
    void otherUsersConnectionsAreIgnored() {
        linked("needs_reconnect", daysAgo(1), daysAgo(30));

        assertThat(facts.staleAccountIds(UUID.randomUUID(), CUTOFF)).isEqualTo(Set.of());
    }
}
