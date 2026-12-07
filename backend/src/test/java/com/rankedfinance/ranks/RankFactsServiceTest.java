package com.rankedfinance.ranks;

import static org.assertj.core.api.Assertions.assertThat;

import com.rankedfinance.TestOwner;
import com.rankedfinance.TestcontainersConfiguration;
import com.rankedfinance.accounts.AccountKind;
import com.rankedfinance.accounts.AccountRepository;
import com.rankedfinance.accounts.DebtType;
import com.rankedfinance.accounts.NewAsset;
import com.rankedfinance.accounts.NewManualAccount;
import com.rankedfinance.accounts.UpdateReminder;
import com.rankedfinance.categories.CategoryRepository;
import com.rankedfinance.categories.MonthlyTotalsRepository;
import com.rankedfinance.categories.StarterData;
import com.rankedfinance.common.UserWriteLock;
import com.rankedfinance.networth.NetWorthRepository;
import com.rankedfinance.networth.NetWorthService;
import com.rankedfinance.user.UserRepository;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jdbc.test.autoconfigure.JdbcTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;

/** Reads only, so each test runs in a transaction that is rolled back. */
@JdbcTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({
    TestcontainersConfiguration.class,
    RankFactsServiceTest.Config.class,
    RankFactsService.class,
    RankFactsRepository.class,
    RankDefinitions.class,
    MonthlyTotalsRepository.class,
    CategoryRepository.class,
    StarterData.class,
    AccountRepository.class,
    NetWorthService.class,
    NetWorthRepository.class,
    UserRepository.class,
    UserWriteLock.class
})
class RankFactsServiceTest {

    /** 3:00 PM on Dec 6 for the owner (New York until a zone is set). */
    static final LocalDate TODAY = LocalDate.of(2026, 12, 6);

    static final Instant NOON = Instant.parse("2026-12-06T20:00:00Z");

    @TestConfiguration
    static class Config {
        @Bean
        MovableClock clock() {
            return new MovableClock(NOON);
        }
    }

    @Autowired RankFactsService facts;
    @Autowired RankDefinitions definitions;
    @Autowired StarterData starterData;
    @Autowired CategoryRepository categories;
    @Autowired MonthlyTotalsRepository monthlyTotals;
    @Autowired AccountRepository accounts;
    @Autowired NetWorthService netWorth;
    @Autowired UserRepository users;
    @Autowired JdbcClient jdbc;
    @Autowired MovableClock clock;

    UUID owner;

    @BeforeEach
    void setUp() {
        // Other test classes truncate every table, so load again rather than rely on startup.
        starterData.load();
        definitions.load();
        owner = TestOwner.create(users);
        clock.set(NOON); // the clock bean is shared by every test in the class
    }

    private UUID account(AccountKind kind, String currency) {
        return accounts.insertManual(
                owner,
                new NewManualAccount(
                        "Account", null, null, kind, currency, null, null, UpdateReminder.MONTHLY));
    }

    private UUID account(AccountKind kind, LocalDate date, String balance) {
        UUID id = account(kind, "USD");
        snapshot(id, date, balance);
        return id;
    }

    private UUID debt(DebtType type, String apr, LocalDate date, String balance) {
        UUID id =
                accounts.insertManual(
                        owner,
                        new NewManualAccount(
                                "Debt",
                                null,
                                null,
                                AccountKind.DEBT,
                                "USD",
                                new BigDecimal(apr),
                                null,
                                UpdateReminder.MONTHLY,
                                type));
        snapshot(id, date, balance);
        return id;
    }

    private void snapshot(UUID accountId, LocalDate date, String balance) {
        accounts.upsertSnapshot(owner, accountId, date, new BigDecimal(balance));
    }

    private void set(UUID accountId, String column, Object value) {
        // The column name comes from this test, never from input.
        jdbc.sql("update accounts set " + column + " = :v where id = :id")
                .param("v", value)
                .param("id", accountId)
                .update();
    }

    private void spend(UUID accountId, LocalDate date, String amount, String categoryKey) {
        UUID id = UUID.randomUUID();
        jdbc.sql(
                        """
                        insert into transactions (id, user_id, account_id, provider_transaction_id,
                          date, amount, currency, pending, description, category_id)
                        values (:id, :u, :a, :p, :date, :amount, 'USD', false, 'x', :c)
                        """)
                .param("id", id)
                .param("u", owner)
                .param("a", accountId)
                .param("p", id.toString())
                .param("date", date)
                .param("amount", new BigDecimal(amount))
                .param("c", categories.findByKey(categoryKey).orElseThrow().id())
                .update();
    }

    @Test
    void netWorthMatchesHome() {
        account(AccountKind.CASH, TODAY.minusDays(5), "5000.00"); // no row today: latest balance
        account(AccountKind.INVESTMENT, TODAY, "20000.00");
        debt(DebtType.AUTO, "6.500", TODAY, "3250.50");
        UUID home =
                accounts.insertAsset(
                        owner,
                        new NewAsset(
                                "Home",
                                AccountKind.PROPERTY,
                                "USD",
                                UpdateReminder.QUARTERLY,
                                null,
                                com.rankedfinance.accounts.ValuationSource.MANUAL,
                                null,
                                null,
                                TODAY.minusDays(40),
                                null));
        snapshot(home, TODAY.minusDays(40), "300000.00");
        // Not counted: the other currency, an open duplicate question, and an account closed today.
        UUID cad = account(AccountKind.CASH, "CAD");
        snapshot(cad, TODAY, "999.00");
        UUID original = account(AccountKind.CASH, TODAY, "0.00");
        UUID duplicate = account(AccountKind.CASH, TODAY, "777.00");
        set(duplicate, "possible_duplicate_of", original);
        UUID closed = account(AccountKind.CASH, TODAY, "123.00");
        accounts.setClosedOn(owner, closed, TODAY);

        RankFacts today = facts.factsFor(owner, TODAY);

        assertThat(today.netWorth()).isEqualByComparingTo("321749.50");
        assertThat(today.netWorth())
                .isEqualByComparingTo(new BigDecimal(netWorth.netWorth(owner).total()));
        assertThat(today.hasCountedAccount()).isTrue();
    }

    @Test
    void todayIsTheOwnersDateNotTheServers() {
        users.updateTimeZone(owner, "America/Los_Angeles");
        account(AccountKind.CASH, TODAY.minusDays(5), "5000.00"); // no row today
        // 9:00 PM on Dec 6 in Los Angeles; the server's UTC date is already Dec 7.
        clock.set(Instant.parse("2026-12-07T05:00:00Z"));

        // Dec 6 is still today for the owner, so the latest balance stands in for today's row.
        RankFacts today = facts.factsFor(owner, TODAY);

        assertThat(today.hasCountedAccount()).isTrue();
        assertThat(today.netWorth()).isEqualByComparingTo("5000.00");
    }

    @Test
    void onlyMarkedCashIsTheEmergencyFund() {
        UUID savings = account(AccountKind.CASH, TODAY, "1500.00");
        set(savings, "emergency_fund", true);
        account(AccountKind.CASH, TODAY, "700.00"); // cash, but not marked
        account(AccountKind.INVESTMENT, TODAY, "50000.00");
        account(AccountKind.RETIREMENT, TODAY, "8000.00");
        // Marked, but not counted: it is in the other currency.
        UUID cad = account(AccountKind.CASH, "CAD");
        snapshot(cad, TODAY, "400.00");
        set(cad, "emergency_fund", true);

        RankFacts today = facts.factsFor(owner, TODAY);

        assertThat(today.hasEmergencyFundAccount()).isTrue();
        assertThat(today.emergencyFund()).isEqualByComparingTo("1500.00");
        assertThat(today.brokerage()).isEqualByComparingTo("50000.00");
        assertThat(today.investedAssets()).isEqualByComparingTo("60200.00");
    }

    @Test
    void noMarkedAccountMeansNoEmergencyFund() {
        account(AccountKind.CASH, TODAY, "9000.00");

        RankFacts today = facts.factsFor(owner, TODAY);

        assertThat(today.hasEmergencyFundAccount()).isFalse();
        assertThat(today.emergencyFund()).isEqualByComparingTo("0.00");
    }

    @Test
    void aPastDayUsesThatDaysBalances() {
        LocalDate past = TODAY.minusDays(5);
        UUID checking = account(AccountKind.CASH, past, "100.00");
        snapshot(checking, TODAY, "900.00");
        account(AccountKind.INVESTMENT, TODAY, "4000.00"); // no row on the past day
        // Closed on the past day: counted the day before, not on the day itself.
        UUID closed = account(AccountKind.CASH, past.minusDays(1), "50.00");
        snapshot(closed, past, "50.00");
        accounts.setClosedOn(owner, closed, past);

        assertThat(facts.factsFor(owner, past).netWorth()).isEqualByComparingTo("100.00");
        assertThat(facts.factsFor(owner, past.minusDays(1)).netWorth())
                .isEqualByComparingTo("50.00");
        assertThat(facts.factsFor(owner, TODAY).netWorth()).isEqualByComparingTo("4900.00");
    }

    @Test
    void aPastDayWithNoRowsHasNoCountedAccount() {
        account(AccountKind.CASH, TODAY, "900.00");

        RankFacts before = facts.factsFor(owner, TODAY.minusDays(1));

        assertThat(before.hasCountedAccount()).isFalse();
        assertThat(before.netWorth()).isEqualByComparingTo("0.00");
    }

    @Test
    void debtsUseThatDaysBalanceAndTheCardRule() {
        LocalDate past = TODAY.minusDays(3);
        UUID card = debt(DebtType.CARD, "24.990", past, "800.00");
        snapshot(card, TODAY, "0.00");
        UUID paidInFull = debt(DebtType.CARD, "19.990", TODAY, "450.00");
        set(paidInFull, "pays_in_full", true);
        debt(DebtType.STUDENT, "4.500", TODAY, "12000.00");

        assertThat(facts.factsFor(owner, past).debts())
                .containsExactly(
                        new RankFacts.Debt(
                                card,
                                DebtType.CARD,
                                new BigDecimal("800.00"),
                                new BigDecimal("24.990"),
                                true));
        assertThat(facts.factsFor(owner, TODAY).debts())
                .extracting(RankFacts.Debt::type, d -> d.balance().toPlainString(), d -> d.isDebt())
                .containsExactlyInAnyOrder(
                        org.assertj.core.groups.Tuple.tuple(DebtType.CARD, "0.00", false),
                        org.assertj.core.groups.Tuple.tuple(DebtType.CARD, "450.00", false),
                        org.assertj.core.groups.Tuple.tuple(DebtType.STUDENT, "12000.00", true));
        assertThat(facts.factsFor(owner, TODAY).netWorth()).isEqualByComparingTo("-12450.00");
    }

    @Test
    void spendingUsesTheMonthsBeforeThatDate() {
        UUID checking = account(AccountKind.CASH, TODAY, "100.00");
        spend(checking, LocalDate.of(2026, 8, 1), "-500.00", "food.groceries");
        spend(checking, LocalDate.of(2026, 9, 10), "-1000.00", "food.groceries");
        spend(checking, LocalDate.of(2026, 10, 10), "-2000.00", "food.groceries");
        spend(checking, LocalDate.of(2026, 10, 12), "-300.00", "debt.student_loan");
        spend(checking, LocalDate.of(2026, 11, 10), "-3000.00", "food.groceries");
        spend(checking, LocalDate.of(2026, 12, 2), "-9999.00", "food.groceries"); // this month
        monthlyTotals.recompute(
                owner,
                Set.of(
                        YearMonth.of(2026, 8),
                        YearMonth.of(2026, 9),
                        YearMonth.of(2026, 10),
                        YearMonth.of(2026, 11),
                        YearMonth.of(2026, 12)));

        // Dec 6 reads every complete month the data covers, up to six: Aug, Sep, Oct, Nov are
        // 500 / 1,000 / 2,300 / 3,000, so the median is the mean of the middle two.
        RankFacts december = facts.factsFor(owner, TODAY);
        assertThat(december.monthlySpending().orElseThrow()).isEqualByComparingTo("1650.00");
        assertThat(december.monthlySpendingWithoutDebtPayments().orElseThrow())
                .isEqualByComparingTo("1500.00");

        // Nov 15 reads Aug, Sep, Oct: 500 / 1,000 / 2,300.
        RankFacts november = facts.factsFor(owner, LocalDate.of(2026, 11, 15));
        assertThat(november.monthlySpending().orElseThrow()).isEqualByComparingTo("1000.00");

        // Sep 20 has one full month behind it, which is not enough for a median.
        assertThat(facts.factsFor(owner, LocalDate.of(2026, 9, 20)).monthlySpending()).isEmpty();
    }

    @Test
    void theMedianReadsTheLatestSixMonths() {
        UUID checking = account(AccountKind.CASH, TODAY, "20000.00");
        set(checking, "emergency_fund", true);
        // A seventh, older month the median must not read.
        spend(checking, LocalDate.of(2026, 5, 1), "-9000.00", "food.groceries");
        String[] oldestFirst = {"1000", "1000", "1000", "3000", "3000", "3000"};
        Set<YearMonth> months = new java.util.HashSet<>(Set.of(YearMonth.of(2026, 5)));
        for (int i = 0; i < oldestFirst.length; i++) {
            YearMonth month = YearMonth.of(2026, 6 + i);
            spend(checking, month.atDay(10), "-" + oldestFirst[i] + ".00", "food.groceries");
            months.add(month);
        }
        monthlyTotals.recompute(owner, months);

        RankFacts today = facts.factsFor(owner, TODAY);

        assertThat(today.monthlySpending().orElseThrow()).isEqualByComparingTo("2000.00");
        RankResult.Status gold =
                RankEvaluator.evaluate(today, definitions.rules()).statuses().get(Rank.GOLD);
        assertThat(gold.progress())
                .isEqualTo(
                        new RankResult.Target(
                                new BigDecimal("20000.00"), new BigDecimal("6000.00")));
    }

    @Test
    void incomeAndInvestedCoverTheWindowEndingThatDay() {
        UUID checking = account(AccountKind.CASH, TODAY, "100.00");
        LocalDate first = TODAY.minusDays(89); // the first of the 90 days
        spend(checking, first.minusDays(1), "1000.00", "income.paycheck"); // one day too old
        spend(checking, first, "2000.00", "income.paycheck");
        spend(checking, TODAY, "3000.00", "income.paycheck");
        spend(checking, TODAY, "-600.00", "transfer.investment");

        RankFacts today = facts.factsFor(owner, TODAY);
        assertThat(today.income()).isEqualByComparingTo("5000.00");
        assertThat(today.invested()).isEqualByComparingTo("600.00");

        // The day before, today's rows are not in the window and the older paycheck is.
        RankFacts yesterday = facts.factsFor(owner, TODAY.minusDays(1));
        assertThat(yesterday.income()).isEqualByComparingTo("3000.00");
        assertThat(yesterday.invested()).isEqualByComparingTo("0.00");
    }

    // A replay loads its whole range at once; each day must still read only its own numbers.
    // The range crosses a month boundary, and there are more months of spending than the median
    // reads, so a preload that reaches back too few months gives a wrong median.
    @Test
    void aRangeOfDaysGivesEachDayTheFactsItHasAlone() {
        UUID checking = account(AccountKind.CASH, "USD");
        set(checking, "emergency_fund", true);
        UUID k401 = account(AccountKind.RETIREMENT, "USD");
        set(k401, "monthly_contribution", new BigDecimal("600.00"));
        UUID card = debt(DebtType.CARD, "24.000", TODAY.minusDays(3), "250.00");
        LocalDate from = TODAY.minusDays(8); // Nov 28
        for (int i = 0; i <= 8; i++) {
            snapshot(checking, from.plusDays(i), (900 + 50 * i) + ".00");
        }
        snapshot(k401, from.plusDays(2), "7000.00");
        snapshot(card, TODAY.minusDays(1), "0.00");
        spend(checking, from.minusDays(89), "1000.00", "income.paycheck"); // only day one's window
        spend(checking, from.plusDays(1), "2000.00", "income.paycheck");
        spend(checking, from.plusDays(3), "-400.00", "transfer.investment");
        // May to November: 100, 200 … 700. Seven months, one more than the median reads.
        Set<YearMonth> months = new java.util.HashSet<>();
        for (int i = 0; i < 7; i++) {
            YearMonth month = YearMonth.of(2026, 5 + i);
            spend(checking, month.atDay(1), "-" + (100 * (i + 1)) + ".00", "food.groceries");
            months.add(month);
        }
        monthlyTotals.recompute(owner, months);

        RankFactsService.Context range = facts.context(owner, TODAY, from, TODAY);

        for (LocalDate day : from.datesUntil(TODAY.plusDays(1)).toList()) {
            assertThat(facts.factsFor(range, day))
                    .as("%s", day)
                    .isEqualTo(facts.factsFor(owner, day));
        }
        // Nov 28 reads May to October; Dec 6 reads June to November.
        assertThat(facts.factsFor(range, from).monthlySpending().orElseThrow())
                .isEqualByComparingTo("350.00");
        assertThat(facts.factsFor(range, TODAY).monthlySpending().orElseThrow())
                .isEqualByComparingTo("450.00");
        assertThat(facts.factsFor(range, from).income()).isEqualByComparingTo("1000.00");
        assertThat(facts.factsFor(range, TODAY).income()).isEqualByComparingTo("2000.00");
        assertThat(facts.factsFor(range, TODAY).invested()).isEqualByComparingTo("2200.00");
        assertThat(facts.factsFor(range, from).emergencyFund()).isEqualByComparingTo("900.00");
        assertThat(facts.factsFor(range, TODAY).emergencyFund()).isEqualByComparingTo("1300.00");
    }
}
