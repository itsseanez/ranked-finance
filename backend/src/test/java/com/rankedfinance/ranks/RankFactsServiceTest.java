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
    com.rankedfinance.networth.NetWorthService.class,
    com.rankedfinance.networth.NetWorthRepository.class,
    RankFactsRepository.class,
    RankDefinitions.class,
    MonthlyTotalsRepository.class,
    CategoryRepository.class,
    StarterData.class,
    AccountRepository.class,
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
    @Autowired com.rankedfinance.networth.NetWorthService netWorth;
    @Autowired RankDefinitions definitions;
    @Autowired StarterData starterData;
    @Autowired CategoryRepository categories;
    @Autowired MonthlyTotalsRepository monthlyTotals;
    @Autowired AccountRepository accounts;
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

    // Uses Home's counted rule (NetWorthCounting): the other currency, an open duplicate question,
    // and an account closed today are left out. The unflagged home and the auto loan are counted
    // accounts that Diamond to Legend don't add up.
    @Test
    void countsWhatHomeCounts() {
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

        assertThat(today.investedAssets()).isEqualByComparingTo("25000.00");
        assertThat(today.hasCountedAccount()).isTrue();
    }

    @Test
    void preTaxDiscountLeavesNetWorthAlone() {
        UUID savings = account(AccountKind.CASH, TODAY, "10000.00");
        set(savings, "emergency_fund", true);
        account(AccountKind.RETIREMENT, TODAY, "100000.00");
        UUID roth = account(AccountKind.RETIREMENT, TODAY, "40000.00");
        set(roth, "tax_treatment", "roth");

        RankFacts today = facts.factsFor(owner, TODAY);

        // 10,000 cash + 100,000 x 85% + 40,000 Roth in full.
        assertThat(today.investedAssets()).isEqualByComparingTo("135000.00");
        assertThat(today.emergencyFund()).isEqualByComparingTo("10000.00");
        assertThat(netWorth.netWorth(owner).total()).isEqualTo("150000.00");
    }

    @Test
    void theGrowingPartCountsPreTaxMoneyAtTheDiscountToo() {
        var k401 =
                com.rankedfinance.accounts.AccountBuilder.account()
                        .kind(AccountKind.RETIREMENT)
                        .build();
        var roth =
                com.rankedfinance.accounts.AccountBuilder.account()
                        .kind(AccountKind.RETIREMENT)
                        .taxTreatment("roth")
                        .build();
        var day =
                new RankFactsService.CountedDay(
                        java.util.List.of(k401, roth),
                        java.util.Map.of(
                                k401.id(), new BigDecimal("100000.00"),
                                roth.id(), new BigDecimal("40000.00")));

        var balances = RankFactsService.balances(day, true, new BigDecimal("0.15"));

        assertThat(balances.growingAssets()).isEqualByComparingTo("125000.00");
        assertThat(balances.investedAssets()).isEqualByComparingTo("125000.00");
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
        assertThat(today.investedAssets()).isEqualByComparingTo("5000.00");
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
        // 1,500 + 700 cash, 50,000 invested, and the 8,000 retirement account at 85%.
        assertThat(today.investedAssets()).isEqualByComparingTo("59000.00");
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

        assertThat(facts.factsFor(owner, past).investedAssets()).isEqualByComparingTo("100.00");
        assertThat(facts.factsFor(owner, past.minusDays(1)).investedAssets())
                .isEqualByComparingTo("50.00");
        assertThat(facts.factsFor(owner, TODAY).investedAssets()).isEqualByComparingTo("4900.00");
    }

    @Test
    void aPastDayWithNoRowsHasNoCountedAccount() {
        account(AccountKind.CASH, TODAY, "900.00");

        RankFacts before = facts.factsFor(owner, TODAY.minusDays(1));

        assertThat(before.hasCountedAccount()).isFalse();
        assertThat(before.investedAssets()).isEqualByComparingTo("0.00");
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

        // Dec 6 reads every complete month the data covers, up to twelve: Aug, Sep, Oct, Nov
        // are 500 / 1,000 / 2,300 / 3,000, so the average is 1,700.
        RankFacts december = facts.factsFor(owner, TODAY);
        assertThat(december.monthlySpending().orElseThrow()).isEqualByComparingTo("1700.00");
        assertThat(december.monthlySpendingWithoutDebtPayments().orElseThrow())
                .isEqualByComparingTo("1625.00");

        // Nov 15 reads Aug, Sep, Oct: 500 / 1,000 / 2,300.
        RankFacts november = facts.factsFor(owner, LocalDate.of(2026, 11, 15));
        assertThat(november.monthlySpending().orElseThrow()).isEqualByComparingTo("1266.67");

        // Sep 20 has one full month behind it, which is not enough for an average.
        assertThat(facts.factsFor(owner, LocalDate.of(2026, 9, 20)).monthlySpending()).isEmpty();
    }

    @Test
    void theAverageReadsTheLatestTwelveMonths() {
        UUID checking = account(AccountKind.CASH, TODAY, "20000.00");
        set(checking, "emergency_fund", true);
        // A thirteenth, older month the average must not read.
        spend(checking, LocalDate.of(2025, 11, 1), "-9000.00", "food.groceries");
        String[] oldestFirst = {
            "1000", "1000", "1000", "1000", "1000", "1000",
            "3000", "3000", "3000", "3000", "3000", "3000"
        };
        Set<YearMonth> months = new java.util.HashSet<>(Set.of(YearMonth.of(2025, 11)));
        for (int i = 0; i < oldestFirst.length; i++) {
            YearMonth month = YearMonth.of(2025, 12).plusMonths(i);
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

    private static final LocalDate DEC_9 = LocalDate.of(2026, 12, 9);

    @Test
    void calendarMonthWindowIsLastCompleteMonth() {
        clock.set(Instant.parse("2026-12-09T20:00:00Z"));
        UUID checking = account(AccountKind.CASH, DEC_9, "100.00");
        UUID k401 = account(AccountKind.RETIREMENT, DEC_9, "5000.00");
        set(k401, "monthly_contribution", new BigDecimal("600.00"));
        spend(checking, LocalDate.of(2026, 10, 31), "1000.00", "income.paycheck"); // too early
        spend(checking, LocalDate.of(2026, 11, 1), "2000.00", "income.paycheck");
        spend(checking, LocalDate.of(2026, 11, 30), "3000.00", "income.paycheck");
        spend(checking, LocalDate.of(2026, 12, 1), "4000.00", "income.paycheck"); // this month
        spend(checking, LocalDate.of(2026, 11, 30), "-700.00", "transfer.investment");
        spend(checking, LocalDate.of(2026, 12, 1), "-50.00", "transfer.investment");

        RankFacts.HabitWindow window = facts.factsFor(owner, DEC_9).investing().orElseThrow();

        assertThat(window.from()).isEqualTo(LocalDate.of(2026, 11, 1));
        assertThat(window.to()).isEqualTo(LocalDate.of(2026, 11, 30));
        assertThat(window.income()).isEqualByComparingTo("5600.00");
        // Income is 5,000 of deposits plus the entered 600. 700 seen, plus the entered 600 a month
        // exactly once.
        assertThat(window.invested()).isEqualByComparingTo("1300.00");
    }

    @Test
    void payrollContributionsCountTowardPlatinum() {
        clock.set(Instant.parse("2026-12-09T20:00:00Z"));
        UUID checking = account(AccountKind.CASH, DEC_9, "100.00");
        UUID k401 = account(AccountKind.RETIREMENT, DEC_9, "5000.00");
        set(k401, "monthly_contribution", new BigDecimal("900.00"));
        spend(checking, LocalDate.of(2026, 11, 1), "5000.00", "income.paycheck");

        RankFacts today = facts.factsFor(owner, DEC_9);
        RankFacts.HabitWindow window = today.investing().orElseThrow();

        assertThat(window.invested()).isEqualByComparingTo("900.00");
        assertThat(window.income()).isEqualByComparingTo("5900.00");
        // 900 / 5,900 is about 15.25%, over Platinum's 15%.
        assertThat(window.invested().divide(window.income(), 4, java.math.RoundingMode.HALF_UP))
                .isGreaterThan(new BigDecimal("0.15"));
        assertThat(
                        RankEvaluator.investedEnough(
                                window.income(), window.invested(), definitions.rules()))
                .isTrue();
        RankResult.Status platinum =
                RankEvaluator.evaluate(today, definitions.rules()).statuses().get(Rank.PLATINUM);
        assertThat(platinum.outcome()).isEqualTo(Outcome.MET);
    }

    @Test
    void anEnteredContributionWithoutDepositIncomeStaysAtNeedsIncome() {
        clock.set(Instant.parse("2026-12-09T20:00:00Z"));
        UUID checking = account(AccountKind.CASH, DEC_9, "100.00");
        UUID k401 = account(AccountKind.RETIREMENT, DEC_9, "5000.00");
        set(k401, "monthly_contribution", new BigDecimal("900.00"));
        spend(checking, LocalDate.of(2026, 11, 1), "-20.00", "food.groceries");

        RankFacts today = facts.factsFor(owner, DEC_9);
        RankFacts.HabitWindow window = today.investing().orElseThrow();

        assertThat(window.income()).isEqualByComparingTo("0.00");
        assertThat(window.invested()).isEqualByComparingTo("900.00");
        RankResult.Status platinum =
                RankEvaluator.evaluate(today, definitions.rules()).statuses().get(Rank.PLATINUM);
        assertThat(platinum.outcome()).isNotEqualTo(Outcome.MET);
        assertThat(platinum.lockedReason()).isEqualTo(RankEvaluator.NEEDS_INCOME);
    }

    @Test
    void bankTransfersCountOnce() {
        clock.set(Instant.parse("2026-12-09T20:00:00Z"));
        UUID checking = account(AccountKind.CASH, DEC_9, "100.00");
        account(AccountKind.INVESTMENT, DEC_9, "5000.00");
        spend(checking, LocalDate.of(2026, 11, 1), "5000.00", "income.paycheck");
        spend(checking, LocalDate.of(2026, 11, 20), "-500.00", "transfer.investment");

        RankFacts.HabitWindow window = facts.factsFor(owner, DEC_9).investing().orElseThrow();

        assertThat(window.invested()).isEqualByComparingTo("500.00");
        assertThat(window.income()).isEqualByComparingTo("5000.00");
    }

    @Test
    void calendarMonthNeedsTheWholeMonth() {
        clock.set(Instant.parse("2026-12-09T20:00:00Z"));
        UUID checking = account(AccountKind.CASH, DEC_9, "100.00");
        assertThat(facts.factsFor(owner, DEC_9).investing()).isEmpty(); // no transactions at all

        spend(checking, LocalDate.of(2026, 11, 2), "10.00", "income.paycheck");
        assertThat(facts.factsFor(owner, DEC_9).investing()).isEmpty();

        spend(checking, LocalDate.of(2026, 11, 1), "10.00", "income.paycheck");
        assertThat(facts.factsFor(owner, DEC_9).investing()).isPresent();
    }

    @Test
    void rollingRatioWindow() {
        jdbc.sql(
                        "update rank_definitions set measure = 'rolling_ratio', window_days = 60"
                                + " where key = 'platinum'")
                .update();
        UUID checking = account(AccountKind.CASH, TODAY, "100.00");
        UUID k401 = account(AccountKind.RETIREMENT, TODAY, "5000.00");
        set(k401, "monthly_contribution", new BigDecimal("300.00"));
        LocalDate first = TODAY.minusDays(59);
        spend(checking, first.minusDays(1), "1000.00", "income.paycheck"); // one day too old
        spend(checking, first, "2000.00", "income.paycheck");
        spend(checking, TODAY, "3000.00", "income.paycheck");
        spend(checking, TODAY, "-600.00", "transfer.investment");

        RankFacts.HabitWindow window = facts.factsFor(owner, TODAY).investing().orElseThrow();

        assertThat(window.from()).isEqualTo(first);
        assertThat(window.to()).isEqualTo(TODAY);
        assertThat(window.income()).isEqualByComparingTo("5600.00");
        // 600 seen plus 300 a month for 60 days (two months); income gets the entered 600 too.
        assertThat(window.invested())
                .isEqualByComparingTo("1200.00")
                .isEqualByComparingTo(
                        new BigDecimal("600.00")
                                .add(RankFactsService.entered(new BigDecimal("300.00"), 60)));
    }

    @Test
    void investedAssetsAverageOverThirtyDays() {
        UUID brokerage = account(AccountKind.INVESTMENT, "USD");
        // 100 for the 20 oldest days of the window, then 200 for the newest 10.
        for (int i = 0; i < 30; i++) {
            snapshot(brokerage, TODAY.minusDays(i), i < 10 ? "200.00" : "100.00");
        }
        // Days before the first snapshot are left out, not counted as zero.
        RankFacts today = facts.factsFor(owner, TODAY);

        assertThat(today.investedAssets()).isEqualByComparingTo("200.00");
        assertThat(today.investedAssetsAverage()).isEqualByComparingTo("133.33");

        // Eight days of history only: 100 for 8 days, none before.
        RankFacts early = facts.factsFor(owner, TODAY.minusDays(21));
        assertThat(early.investedAssetsAverage()).isEqualByComparingTo("100.00");
    }

    // The average is for every rank from Diamond to Legend, not only Legend: with Legend on
    // today's value it is still computed for Diamond's window.
    @Test
    void averageIsComputedWhenOnlyALowerRankAverages() {
        jdbc.sql(
                        "update rank_definitions set measure = 'current', window_days = null"
                                + " where key = 'legend'")
                .update();
        UUID brokerage = account(AccountKind.INVESTMENT, "USD");
        for (int i = 0; i < 30; i++) {
            snapshot(brokerage, TODAY.minusDays(i), i < 10 ? "200.00" : "100.00");
        }

        RankFacts today = facts.factsFor(owner, TODAY);

        assertThat(today.investedAssets()).isEqualByComparingTo("200.00");
        assertThat(today.investedAssetsAverage()).isEqualByComparingTo("133.33");
    }

    @Test
    void noAverageWhenNoRankAverages() {
        jdbc.sql(
                        "update rank_definitions set measure = 'current', window_days = null"
                                + " where key in ('diamond', 'master', 'grandmaster', 'legend')")
                .update();
        UUID brokerage = account(AccountKind.INVESTMENT, "USD");
        for (int i = 0; i < 30; i++) {
            snapshot(brokerage, TODAY.minusDays(i), i < 10 ? "200.00" : "100.00");
        }

        assertThat(facts.factsFor(owner, TODAY).investedAssetsAverage())
                .isEqualByComparingTo("200.00");
    }

    @Test
    void investedAssetsAverageUsesLiveBalancesForTodayWithNoRow() {
        UUID brokerage = account(AccountKind.INVESTMENT, TODAY.minusDays(1), "100.00");
        snapshot(brokerage, TODAY.minusDays(2), "100.00");

        // No row today: the account's latest balance (100.00) stands in.
        assertThat(facts.factsFor(owner, TODAY).investedAssetsAverage())
                .isEqualByComparingTo("100.00");
    }

    // The residence is flagged only after every snapshot in the window was written, yet the
    // rental's equity counts on every day of the window: the flag is read as it is now, like the
    // emergency fund mark, because the app keeps no history of account settings.
    @Test
    void averageUsesTodaysFlag() {
        UUID home = property("Home");
        UUID rental = property("Rental");
        UUID loan = debt(DebtType.MORTGAGE, "3.000", TODAY, "300000.00");
        accounts.setLinkedLoan(owner, rental, loan);
        UUID brokerage = account(AccountKind.INVESTMENT, "USD");
        for (int i = 0; i < 30; i++) {
            snapshot(home, TODAY.minusDays(i), "500000.00");
            snapshot(rental, TODAY.minusDays(i), "400000.00");
            snapshot(loan, TODAY.minusDays(i), "300000.00");
            snapshot(brokerage, TODAY.minusDays(i), "1000.00");
        }
        // Flagged today, after every snapshot in the window was written.
        accounts.setPrimaryResidence(owner, home, true);

        RankFacts today = facts.factsFor(owner, TODAY);

        // The rental's 100,000.00 of equity plus the brokerage, on every day of the window.
        assertThat(today.investedAssets()).isEqualByComparingTo("101000.00");
        assertThat(today.investedAssetsAverage()).isEqualByComparingTo("101000.00");
        assertThat(facts.factsFor(owner, TODAY.minusDays(29)).investedAssets())
                .isEqualByComparingTo("101000.00");
        assertThat(today.accounts())
                .filteredOn(RankFacts.FactAccount::countsTowardLegend)
                .extracting(RankFacts.FactAccount::id)
                .containsExactlyInAnyOrder(rental, loan, brokerage);
    }

    // A flagged residence decides "a residence is flagged" on every day, even a day before its
    // own first snapshot, so the rental's equity doesn't drop out on those days.
    @Test
    void rentalCountsBeforeTheResidencesFirstSnapshot() {
        UUID home = property("Home");
        UUID rental = property("Rental");
        UUID loan = debt(DebtType.MORTGAGE, "3.000", TODAY, "300000.00");
        accounts.setLinkedLoan(owner, rental, loan);
        accounts.setPrimaryResidence(owner, home, true);
        UUID brokerage = account(AccountKind.INVESTMENT, "USD");
        for (int i = 0; i < 30; i++) {
            if (i < 10) {
                snapshot(home, TODAY.minusDays(i), "500000.00"); // the newest 10 days only
            }
            snapshot(rental, TODAY.minusDays(i), "400000.00");
            snapshot(loan, TODAY.minusDays(i), "300000.00");
            snapshot(brokerage, TODAY.minusDays(i), "1000.00");
        }

        RankFacts early = facts.factsFor(owner, TODAY.minusDays(20));

        assertThat(early.investedAssets()).isEqualByComparingTo("101000.00");
        assertThat(early.unchosenPropertyId()).isNull();
        assertThat(early.unlinkedRentalId()).isNull();
        assertThat(facts.factsFor(owner, TODAY).investedAssetsAverage())
                .isEqualByComparingTo("101000.00");
    }

    // "I don't own my home" answers the residence question, so every property is a rental and its
    // equity counts.
    @Test
    void ownsNoHomeMakesARentalCount() {
        UUID rental = property("Rental");
        UUID loan = debt(DebtType.MORTGAGE, "3.000", TODAY, "300000.00");
        accounts.setLinkedLoan(owner, rental, loan);
        snapshot(rental, TODAY, "400000.00");
        account(AccountKind.INVESTMENT, TODAY, "1000.00");

        RankFacts unanswered = facts.factsFor(owner, TODAY);
        assertThat(unanswered.investedAssets()).isEqualByComparingTo("1000.00");
        assertThat(unanswered.unchosenPropertyId()).isEqualTo(rental);

        users.setOwnsNoHome(owner, true);
        RankFacts today = facts.factsFor(owner, TODAY);

        assertThat(today.investedAssets()).isEqualByComparingTo("101000.00");
        assertThat(today.unchosenPropertyId()).isNull();
        assertThat(today.unlinkedRentalId()).isNull();
    }

    // A flagged home, a rental with no loan, and a mortgage linked to nothing: the fact names the
    // rental.
    @Test
    void unlinkedRentalNamesTheRental() {
        UUID home = property("Home");
        UUID rental = property("Rental");
        debt(DebtType.MORTGAGE, "3.000", TODAY, "300000.00");
        snapshot(home, TODAY, "500000.00");
        snapshot(rental, TODAY, "400000.00");
        accounts.setPrimaryResidence(owner, home, true);

        RankFacts today = facts.factsFor(owner, TODAY);

        assertThat(today.unchosenPropertyId()).isNull();
        assertThat(today.unlinkedRentalId()).isEqualTo(rental);
    }

    private UUID property(String name) {
        return accounts.insertAsset(
                owner,
                new NewAsset(
                        name,
                        AccountKind.PROPERTY,
                        "USD",
                        UpdateReminder.QUARTERLY,
                        null,
                        com.rankedfinance.accounts.ValuationSource.MANUAL,
                        null,
                        null,
                        TODAY.minusDays(40),
                        null));
    }

    @Test
    void staleOnlyToday() {
        UUID connection = UUID.randomUUID();
        jdbc.sql(
                        """
                        insert into connections (id, user_id, provider, encrypted_credential, status)
                        values (:id, :u, 'plaid', :cred, 'needs_reconnect')
                        """)
                .param("id", connection)
                .param("u", owner)
                .param("cred", new byte[] {1})
                .update();
        UUID linked = account(AccountKind.CASH, TODAY, "100.00");
        snapshot(linked, TODAY.minusDays(1), "100.00");
        jdbc.sql(
                        """
                        update accounts set source = 'provider', connection_id = :c,
                          provider_account_id = 'p' where id = :id
                        """)
                .param("c", connection)
                .param("id", linked)
                .update();

        RankFactsService.Context range = facts.context(owner, TODAY, TODAY.minusDays(1), TODAY);

        assertThat(facts.factsFor(range, TODAY).accounts())
                .containsExactly(
                        new RankFacts.FactAccount(linked, AccountKind.CASH, false, true, true));
        assertThat(facts.factsFor(range, TODAY.minusDays(1)).accounts())
                .containsExactly(
                        new RankFacts.FactAccount(linked, AccountKind.CASH, false, true, false));
    }

    // A replay loads its whole range at once; each day must still read only its own numbers.
    // The range crosses a month boundary, and there are more months of spending than the average
    // reads, so a preload that reaches back too few months gives a wrong average.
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
        // Nov 28 reads October, Dec 6 reads November.
        spend(checking, LocalDate.of(2026, 10, 5), "1000.00", "income.paycheck");
        spend(checking, LocalDate.of(2026, 11, 5), "2000.00", "income.paycheck");
        spend(checking, LocalDate.of(2026, 11, 8), "-400.00", "transfer.investment");
        // November 2025 to November 2026: 100, 200 … 1,300. Thirteen months, one more than the
        // average reads.
        Set<YearMonth> months = new java.util.HashSet<>();
        for (int i = 0; i < 13; i++) {
            YearMonth month = YearMonth.of(2025, 11).plusMonths(i);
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
        // Nov 28 reads Nov 2025 to October (100 to 1,200); Dec 6 reads Dec 2025 to November.
        assertThat(facts.factsFor(range, from).monthlySpending().orElseThrow())
                .isEqualByComparingTo("650.00");
        assertThat(facts.factsFor(range, TODAY).monthlySpending().orElseThrow())
                .isEqualByComparingTo("750.00");
        assertThat(facts.factsFor(range, from).investing().orElseThrow().income())
                .isEqualByComparingTo("1600.00");
        assertThat(facts.factsFor(range, TODAY).investing().orElseThrow().income())
                .isEqualByComparingTo("2600.00");
        // 400 seen plus the entered 600 a month.
        assertThat(facts.factsFor(range, TODAY).investing().orElseThrow().invested())
                .isEqualByComparingTo("1000.00");
        assertThat(facts.factsFor(range, from).emergencyFund()).isEqualByComparingTo("900.00");
        assertThat(facts.factsFor(range, TODAY).emergencyFund()).isEqualByComparingTo("1300.00");
    }
}
