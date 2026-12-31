package com.rankedfinance.reports;

import static org.assertj.core.api.Assertions.assertThat;

import com.rankedfinance.TestHousehold;
import com.rankedfinance.TestOwner;
import com.rankedfinance.TestcontainersConfiguration;
import com.rankedfinance.accounts.AccountKind;
import com.rankedfinance.accounts.AccountRepository;
import com.rankedfinance.accounts.NewManualAccount;
import com.rankedfinance.accounts.UpdateReminder;
import com.rankedfinance.categories.CategoryKind;
import com.rankedfinance.categories.CategoryRepository;
import com.rankedfinance.categories.MonthlyTotalsRepository;
import com.rankedfinance.categories.StarterData;
import com.rankedfinance.categories.TagRepository;
import com.rankedfinance.user.UserRepository;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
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
    com.rankedfinance.common.HouseholdWriteLock.class,
    TestcontainersConfiguration.class,
    MonthlyTotalsRepository.class,
    CategoryRepository.class,
    StarterData.class,
    AccountRepository.class,
    UserRepository.class,
    ReportTotals.class,
    TagRepository.class
})
class ReportTotalsTest {

    static final YearMonth OCT = YearMonth.of(2026, 10);
    static final YearMonth NOV = YearMonth.of(2026, 11);
    static final LocalDate NOV_10 = LocalDate.of(2026, 11, 10);
    static final ReportRange NOV_RANGE =
            new ReportRange("last_month", NOV.atDay(1), NOV.atEndOfMonth());
    static final ReportFilter NONE = new ReportFilter(null, null, null);

    @Autowired ReportTotals reports;
    @Autowired MonthlyTotalsRepository totals;
    @Autowired CategoryRepository categories;
    @Autowired StarterData starterData;
    @Autowired AccountRepository accounts;
    @Autowired TagRepository tags;
    @Autowired JdbcClient jdbc;

    UUID owner;
    UUID household;
    UUID checking;
    UUID card;

    @BeforeEach
    void setUp() {
        starterData.load();
        owner = TestOwner.create(jdbc);
        household = TestOwner.householdOf(jdbc, owner);
        TestHousehold.enter(household);
        checking = account("Checking", AccountKind.CASH, "USD");
        card = account("Card", AccountKind.DEBT, "USD");
    }

    private UUID account(String name, AccountKind kind, String currency) {
        return accounts.insertManual(
                TestOwner.householdOf(jdbc, owner),
                owner,
                new NewManualAccount(
                        name,
                        null,
                        null,
                        kind,
                        currency,
                        kind == AccountKind.DEBT ? new BigDecimal("5.000") : null,
                        null,
                        UpdateReminder.MONTHLY));
    }

    private UUID add(
            UUID accountId,
            LocalDate date,
            String amount,
            String categoryKey,
            boolean pending,
            String merchantKey) {
        UUID id = UUID.randomUUID();
        UUID categoryId =
                categoryKey == null ? null : categories.findByKey(categoryKey).orElseThrow().id();
        jdbc.sql(
                        """
                        insert into transactions (id, household_id, account_id, provider_transaction_id,
                          date, amount, currency, pending, description, category_id,
                          merchant, merchant_key)
                        values (:id, (select household_id from accounts where id = :a), :a, :p, :date, :amount, 'USD', :pending, 'x', :c,
                          :merchant, :mk)
                        """)
                .param("id", id)
                .param("a", accountId)
                .param("p", id.toString())
                .param("date", date)
                .param("amount", new BigDecimal(amount))
                .param("pending", pending)
                .param("c", categoryId)
                .param("merchant", merchantKey == null ? null : merchantKey.toUpperCase())
                .param("mk", merchantKey)
                .update();
        return id;
    }

    private UUID add(UUID accountId, String amount, String categoryKey) {
        return add(accountId, NOV_10, amount, categoryKey, false, null);
    }

    private UUID add(UUID accountId, String amount, String categoryKey, String merchantKey) {
        return add(accountId, NOV_10, amount, categoryKey, false, merchantKey);
    }

    private void recompute() {
        totals.recompute(household, Set.of(OCT, NOV));
    }

    private static Map<String, BigDecimal> byCategory(List<MonthCategoryTotal> rows) {
        return rows.stream()
                .collect(Collectors.toMap(r -> r.month() + "/" + r.categoryKey(), r -> r.amount()));
    }

    private BigDecimal spending(List<MonthCategoryTotal> rows) {
        return rows.stream()
                .filter(r -> r.kind() == CategoryKind.SPENDING)
                .map(MonthCategoryTotal::amount)
                .reduce(BigDecimal.ZERO, BigDecimal::add)
                .negate();
    }

    private BigDecimal income(List<MonthCategoryTotal> rows) {
        return rows.stream()
                .filter(r -> r.kind() == CategoryKind.INCOME)
                .map(MonthCategoryTotal::amount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    @Test
    void bothPathsAgreeOnWholeMonths() {
        UUID cad = account("CAD card", AccountKind.DEBT, "CAD");
        UUID savings = account("Savings", AccountKind.CASH, "USD");
        add(card, "-40.00", "food.groceries");
        add(card, LocalDate.of(2026, 10, 3), "-25.00", "food.restaurants", false, null);
        add(card, "-80.00", "shopping.clothing");
        add(card, "30.00", "shopping.clothing"); // refund
        add(checking, "2000.00", "income.paycheck");
        add(card, NOV_10, "-99.00", "food.groceries", true, null); // pending
        UUID parent = add(checking, "-100.00", "food.groceries");
        for (String[] line :
                new String[][] {{"-70.00", "food.groceries"}, {"-30.00", "shopping.home"}}) {
            UUID child = add(checking, line[0], line[1]);
            jdbc.sql("update transactions set parent_transaction_id = :p where id = :id")
                    .param("p", parent)
                    .param("id", child)
                    .update();
        }
        add(checking, "-12.00", null); // uncategorized
        add(checking, "-500.00", "transfer.between_accounts");
        add(savings, "500.00", "transfer.between_accounts");
        add(cad, "-900.00", "food.groceries");
        recompute();
        ReportRange range = new ReportRange("custom", OCT.atDay(1), NOV.atEndOfMonth());

        for (ReportFilter filter :
                List.of(
                        NONE,
                        new ReportFilter(null, Set.of("food.groceries", "uncategorized"), null))) {
            var fast = reports.byMonthAndCategory(household, range, filter);
            var slow = reports.fromTransactions(household, range, filter);
            assertThat(byCategory(slow)).isEqualTo(byCategory(fast));
            assertThat(fast).isNotEmpty();
        }
        var all = reports.byMonthAndCategory(household, range, NONE);
        assertThat(byCategory(all)).containsKey("2026-11/uncategorized");
        assertThat(spending(all)).isEqualByComparingTo("227.00"); // CAD and pending left out
        assertThat(income(all)).isEqualByComparingTo("2000.00");
    }

    @Test
    void accountFilterCountsOnlyThatAccount() {
        add(checking, "-40.00", "food.groceries");
        add(card, "-60.00", "food.groceries");
        add(checking, "1000.00", "income.paycheck");
        recompute();

        var rows =
                reports.byMonthAndCategory(
                        household, NOV_RANGE, new ReportFilter(Set.of(checking), null, null));

        assertThat(spending(rows)).isEqualByComparingTo("40.00");
        assertThat(income(rows)).isEqualByComparingTo("1000.00");
    }

    @Test
    void transfersStayOutWhenOneSideIsFilteredOut() {
        UUID savings = account("Savings", AccountKind.CASH, "USD");
        add(checking, "-500.00", "transfer.between_accounts");
        add(savings, "500.00", "transfer.between_accounts");
        add(checking, "-10.00", "food.groceries");
        recompute();

        var rows =
                reports.byMonthAndCategory(
                        household, NOV_RANGE, new ReportFilter(Set.of(checking), null, null));

        assertThat(spending(rows)).isEqualByComparingTo("10.00");
        assertThat(income(rows)).isEqualByComparingTo("0");
    }

    @Test
    void merchantFilterAndTopMerchants() {
        add(card, "-50.00", "food.groceries", "kroger");
        add(card, "-30.00", "food.groceries", "kroger");
        add(card, "-70.00", "shopping.clothing", "target");
        add(card, "-100.00", "shopping.clothing", "amazon");
        add(card, "60.00", "shopping.clothing", "amazon"); // refund
        add(checking, "1000.00", "income.paycheck", "employer");
        recompute();

        var top = reports.topMerchants(household, NOV_RANGE, NONE, 2);

        assertThat(top)
                .extracting(MerchantTotal::merchantKey, MerchantTotal::count)
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple("kroger", 2),
                        org.assertj.core.groups.Tuple.tuple("target", 1));
        assertThat(top.get(0).spending()).isEqualByComparingTo("80.00");
        assertThat(top.get(0).merchant()).isEqualTo("KROGER");
        var all = reports.topMerchants(household, NOV_RANGE, NONE, 10);
        assertThat(all.get(2).merchantKey()).isEqualTo("amazon");
        assertThat(all.get(2).spending()).isEqualByComparingTo("40.00");

        var rows =
                reports.byMonthAndCategory(
                        household, NOV_RANGE, new ReportFilter(null, null, Set.of("target")));
        assertThat(spending(rows)).isEqualByComparingTo("70.00");
        assertThat(income(rows)).isEqualByComparingTo("0");
    }

    @Test
    void partialMonthRangeReadsTransactions() {
        add(card, LocalDate.of(2026, 11, 4), "-1.00", "food.groceries", false, null);
        add(card, LocalDate.of(2026, 11, 5), "-10.00", "food.groceries", false, null);
        add(card, LocalDate.of(2026, 11, 20), "-20.00", "food.groceries", false, null);
        add(card, LocalDate.of(2026, 11, 21), "-100.00", "food.groceries", false, null);
        // monthly_totals is deliberately left stale (never recomputed): only the transactions
        // path can see these rows.
        ReportRange range = ReportRange.parse("custom:2026-11-05..2026-11-20", NOV.atEndOfMonth());

        var rows = reports.byMonthAndCategory(household, range, NONE);

        assertThat(spending(rows)).isEqualByComparingTo("30.00");
    }

    @Test
    void midMonthRangeSplitAgreesWithTransactions() {
        YearMonth sep = YearMonth.of(2026, 9);
        add(card, LocalDate.of(2026, 9, 10), "-1.00", "food.groceries", false, null); // before
        add(card, LocalDate.of(2026, 9, 15), "-10.00", "food.groceries", false, null);
        add(card, LocalDate.of(2026, 9, 30), "-20.00", "shopping.clothing", false, null);
        add(checking, LocalDate.of(2026, 10, 1), "2000.00", "income.paycheck", false, null);
        add(card, LocalDate.of(2026, 10, 18), "-40.00", "food.groceries", false, null);
        add(card, LocalDate.of(2026, 11, 1), "-80.00", "food.groceries", false, null);
        add(card, LocalDate.of(2026, 11, 20), "-160.00", "food.restaurants", false, null);
        add(card, LocalDate.of(2026, 11, 21), "-320.00", "food.groceries", false, null); // after
        add(checking, LocalDate.of(2026, 11, 5), "-12.00", null, false, null); // uncategorized
        totals.recompute(household, Set.of(sep, OCT, NOV));
        ReportRange range = ReportRange.parse("custom:2026-09-15..2026-11-20", NOV.atEndOfMonth());

        for (ReportFilter filter :
                List.of(NONE, new ReportFilter(null, Set.of("food.groceries"), null))) {
            var split = reports.byMonthAndCategory(household, range, filter);
            var slow = reports.fromTransactions(household, range, filter);
            assertThat(split).hasSameSizeAs(byCategory(split).keySet()); // one row per key
            assertThat(byCategory(split)).isEqualTo(byCategory(slow));
        }
        var all = reports.byMonthAndCategory(household, range, NONE);
        assertThat(spending(all)).isEqualByComparingTo("322.00");
        assertThat(all).extracting(MonthCategoryTotal::month).isSorted();
    }

    @Test
    void splitReadsTotalsForWholeMonthsAndTransactionsForEdges() {
        add(card, LocalDate.of(2026, 10, 18), "-40.00", "food.groceries", false, null);
        add(card, LocalDate.of(2026, 11, 2), "-80.00", "food.groceries", false, null);
        totals.recompute(household, Set.of(OCT, NOV));
        // Rows added after the recompute: only a transactions read sees them.
        add(card, LocalDate.of(2026, 10, 20), "-5.00", "food.groceries", false, null);
        add(card, LocalDate.of(2026, 11, 3), "-7.00", "food.groceries", false, null);
        // October is whole (monthly_totals); November 1..10 is an edge (transactions).
        ReportRange range = ReportRange.parse("custom:2026-10-01..2026-11-10", NOV.atEndOfMonth());

        var rows = byCategory(reports.byMonthAndCategory(household, range, NONE));

        assertThat(rows.get("2026-10/food.groceries")).isEqualByComparingTo("-40.00");
        assertThat(rows.get("2026-11/food.groceries")).isEqualByComparingTo("-87.00");
    }

    @Test
    void investedCountsOnlyMovesFromNonInvestmentAccounts() {
        UUID brokerage = account("Brokerage", AccountKind.INVESTMENT, "USD");
        UUID ira = account("IRA", AccountKind.RETIREMENT, "USD");
        add(checking, "-300.00", "transfer.investment");
        add(brokerage, "-900.00", "transfer.investment");
        add(ira, "900.00", "transfer.investment");
        add(checking, "300.00", "transfer.investment"); // money in is not invested
        add(checking, LocalDate.of(2026, 10, 2), "-50.00", "transfer.investment", false, null);
        ReportRange range = new ReportRange("custom", OCT.atDay(1), NOV.atEndOfMonth());

        var invested = reports.investedByMonth(household, range, NONE);

        assertThat(invested).containsOnlyKeys(OCT, NOV);
        assertThat(invested.get(NOV)).isEqualByComparingTo("300.00");
        assertThat(invested.get(OCT)).isEqualByComparingTo("50.00");
    }

    @Test
    void spendingByDayCountsWhatSpendingCountsPerDay() {
        UUID savings = account("Savings", AccountKind.CASH, "USD");
        UUID cad = account("CAD card", AccountKind.DEBT, "CAD");
        LocalDate nov3 = LocalDate.of(2026, 11, 3);
        LocalDate nov4 = LocalDate.of(2026, 11, 4);
        add(card, LocalDate.of(2026, 10, 31), "-1.00", "food.groceries", false, null); // before
        add(card, nov3, "-40.00", "food.groceries", false, "kroger");
        add(card, nov3, "-10.50", "shopping.clothing", false, "target");
        add(card, nov3, "-99.00", "food.groceries", true, null); // pending
        add(checking, nov3, "2000.00", "income.paycheck", false, null);
        add(checking, nov3, "-500.00", "transfer.between_accounts", false, null);
        add(savings, nov3, "500.00", "transfer.between_accounts", false, null);
        add(cad, nov3, "-70.00", "food.groceries", false, null); // another currency
        add(card, nov4, "60.00", "shopping.clothing", false, "target"); // refund beats spending
        add(checking, nov4, "-12.00", null, false, null); // uncategorized is spending
        add(card, LocalDate.of(2026, 12, 1), "-1.00", "food.groceries", false, null); // after
        ReportRange range = new ReportRange("this_month", NOV.atDay(1), NOV.atEndOfMonth());

        var all = reports.spendingByDay(household, range, NONE);

        assertThat(all).containsOnlyKeys(nov3, nov4);
        assertThat(all.get(nov3)).isEqualByComparingTo("50.50");
        assertThat(all.get(nov4)).isEqualByComparingTo("-48.00");
        // The day sums agree with the month total Spending reads.
        assertThat(all.values().stream().reduce(BigDecimal.ZERO, BigDecimal::add))
                .isEqualByComparingTo(spending(reports.fromTransactions(household, range, NONE)));

        assertThat(
                        reports.spendingByDay(
                                household, range, new ReportFilter(Set.of(checking), null, null)))
                .containsOnlyKeys(nov4);
        assertThat(
                        reports.spendingByDay(
                                        household,
                                        range,
                                        new ReportFilter(null, Set.of("food.groceries"), null))
                                .get(nov3))
                .isEqualByComparingTo("40.00");
        assertThat(
                        reports.spendingByDay(
                                        household,
                                        range,
                                        new ReportFilter(null, null, Set.of("target")))
                                .get(nov4))
                .isEqualByComparingTo("-60.00");
        assertThat(reports.spendingByDay(UUID.randomUUID(), range, NONE)).isEmpty();
    }

    @Test
    void flowByDayCountsWhatTheReportCounts() {
        LocalDate nov30 = LocalDate.of(2026, 11, 30);
        add(checking, "3000.00", "income.paycheck");
        add(card, "-200.00", "food.groceries");
        add(card, "50.00", "food.groceries"); // refund
        add(card, NOV_10, "-99.00", "food.groceries", true, null); // pending
        add(checking, "-500.00", "transfer.investment");
        add(card, nov30, "-10.00", "food.groceries", false, null);
        add(card, LocalDate.of(2026, 12, 1), "-10.00", "food.groceries", false, null);

        List<DayFlow> days = reports.flowByDay(household, NOV_RANGE, NONE);

        assertThat(days).extracting(DayFlow::date).containsExactly(NOV_10, nov30);
        assertThat(days.get(0).income()).isEqualByComparingTo("3000");
        assertThat(days.get(0).spending()).isEqualByComparingTo("150");
        assertThat(days.get(1).income()).isEqualByComparingTo("0");
        assertThat(days.get(1).spending()).isEqualByComparingTo("10");
        assertThat(reports.flowByDay(UUID.randomUUID(), NOV_RANGE, NONE)).isEmpty();
    }

    @Test
    void flowByDayFollowsTheFilterAndTheView() {
        LocalDate nov3 = LocalDate.of(2026, 11, 3);
        LocalDate nov5 = LocalDate.of(2026, 11, 5);
        UUID secret = account("Private", AccountKind.CASH, "USD");
        jdbc.sql("update accounts set visibility = 'private' where id = :id")
                .param("id", secret)
                .update();
        add(card, nov3, "-40.00", "food.groceries", false, "kroger");
        add(card, NOV_10, "-70.00", "shopping.clothing", false, "target");
        add(secret, nov5, "-25.00", "food.groceries", false, null);

        assertThat(
                        reports.flowByDay(
                                household,
                                NOV_RANGE,
                                new ReportFilter(null, null, Set.of("kroger"))))
                .extracting(DayFlow::date)
                .containsExactly(nov3);
        assertThat(reports.flowByDay(household, NOV_RANGE, NONE))
                .extracting(DayFlow::date)
                .containsExactly(nov3, NOV_10);
        assertThat(
                        reports.flowByDay(
                                household, NOV_RANGE, new ReportFilter(null, null, null, owner)))
                .extracting(DayFlow::date)
                .contains(nov5);
    }

    @Test
    void incomeByDayCountsOnlyIncomeRowsAndMatchesFromTransactions() {
        UUID savings = account("Savings", AccountKind.CASH, "USD");
        UUID cad = account("CAD checking", AccountKind.CASH, "CAD");
        UUID secret = account("Private", AccountKind.CASH, "USD");
        jdbc.sql("update accounts set visibility = 'private' where id = :id")
                .param("id", secret)
                .update();
        LocalDate nov3 = LocalDate.of(2026, 11, 3);
        LocalDate nov4 = LocalDate.of(2026, 11, 4);
        add(checking, LocalDate.of(2026, 10, 31), "999.00", "income.paycheck", false, "acme");
        add(checking, nov3, "3000.00", "income.paycheck", false, "acme");
        add(checking, nov3, "12.50", "income.interest", false, null);
        add(checking, nov3, "7.50", "income.interest", false, "   ");
        add(checking, nov3, "99.00", "income.paycheck", true, "acme"); // pending
        add(card, nov3, "-40.00", "food.groceries", false, "kroger");
        add(card, nov3, "20.00", "food.groceries", false, "kroger"); // refund
        add(checking, nov3, "-500.00", "transfer.between_accounts", false, null);
        add(savings, nov3, "500.00", "transfer.between_accounts", false, null);
        add(cad, nov3, "700.00", "income.paycheck", false, "cad-corp");
        add(secret, nov3, "55.00", "income.other", false, "secret");
        add(checking, nov4, "-150.00", "income.paycheck", false, "acme"); // reversed
        add(checking, LocalDate.of(2026, 12, 1), "100.00", "income.paycheck", false, "acme");

        var rows = reports.incomeByDay(household, NOV_RANGE, NONE);

        assertThat(rows)
                .extracting(
                        ReportTotals.IncomeDayRow::date,
                        ReportTotals.IncomeDayRow::categoryKey,
                        ReportTotals.IncomeDayRow::merchantKey,
                        ReportTotals.IncomeDayRow::merchant,
                        ReportTotals.IncomeDayRow::count)
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple(nov3, "income.interest", null, null, 2),
                        org.assertj.core.groups.Tuple.tuple(
                                nov3, "income.paycheck", "acme", "ACME", 1),
                        org.assertj.core.groups.Tuple.tuple(
                                nov4, "income.paycheck", "acme", "ACME", 1));
        assertThat(rows.get(0).amount()).isEqualByComparingTo("20.00");
        assertThat(rows.get(1).amount()).isEqualByComparingTo("3000.00");
        assertThat(rows.get(2).amount()).isEqualByComparingTo("-150.00");
        // Sum matches fromTransactions income total.
        BigDecimal sum =
                rows.stream()
                        .map(ReportTotals.IncomeDayRow::amount)
                        .reduce(BigDecimal.ZERO, BigDecimal::add);
        assertThat(sum)
                .isEqualByComparingTo(income(reports.fromTransactions(household, NOV_RANGE, NONE)));

        // Filters apply.
        assertThat(
                        reports.incomeByDay(
                                household,
                                NOV_RANGE,
                                new ReportFilter(null, Set.of("income.interest"), null)))
                .hasSize(1);
        assertThat(
                        reports.incomeByDay(
                                household, NOV_RANGE, new ReportFilter(null, null, Set.of("acme"))))
                .hasSize(2);
        assertThat(
                        reports.incomeByDay(
                                household, NOV_RANGE, new ReportFilter(Set.of(card), null, null)))
                .isEmpty();
        // Just me includes the viewer's private account.
        assertThat(
                        reports.incomeByDay(
                                household, NOV_RANGE, new ReportFilter(null, null, null, owner)))
                .extracting(ReportTotals.IncomeDayRow::merchantKey)
                .contains("secret");
        assertThat(reports.incomeByDay(UUID.randomUUID(), NOV_RANGE, NONE)).isEmpty();
    }

    @Test
    void incomeByPayerAndMonthGroupsByMonthAndNullMerchant() {
        UUID secret = account("Private", AccountKind.CASH, "USD");
        jdbc.sql("update accounts set visibility = 'private' where id = :id")
                .param("id", secret)
                .update();
        add(checking, LocalDate.of(2026, 10, 5), "2500.00", "income.paycheck", false, "acme");
        add(checking, LocalDate.of(2026, 10, 12), "10.00", "income.interest", false, null);
        add(checking, LocalDate.of(2026, 11, 1), "2500.00", "income.paycheck", false, "acme");
        add(checking, LocalDate.of(2026, 11, 3), "-120.00", "income.paycheck", false, "acme");
        add(checking, LocalDate.of(2026, 11, 8), "15.00", "income.interest", false, null);
        add(checking, LocalDate.of(2026, 11, 9), "5.00", "income.dividends", false, "  ");
        add(checking, LocalDate.of(2026, 11, 10), "-30.00", "income.other", false, "clawback");
        add(card, LocalDate.of(2026, 11, 10), "-50.00", "food.groceries", false, "kroger");
        add(secret, LocalDate.of(2026, 11, 11), "77.00", "income.other", false, "secret");
        totals.recompute(household, Set.of(OCT, NOV));
        ReportRange range = new ReportRange("custom", OCT.atDay(1), NOV.atEndOfMonth());

        var rows = reports.incomeByPayerAndMonth(household, range, NONE);

        assertThat(rows)
                .extracting(
                        ReportTotals.IncomePayerMonthRow::month,
                        ReportTotals.IncomePayerMonthRow::merchantKey,
                        ReportTotals.IncomePayerMonthRow::merchant,
                        ReportTotals.IncomePayerMonthRow::count)
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple(OCT, "acme", "ACME", 1),
                        org.assertj.core.groups.Tuple.tuple(OCT, null, null, 1),
                        org.assertj.core.groups.Tuple.tuple(NOV, "acme", "ACME", 2),
                        org.assertj.core.groups.Tuple.tuple(NOV, "clawback", "CLAWBACK", 1),
                        org.assertj.core.groups.Tuple.tuple(NOV, null, null, 2));
        BigDecimal sum =
                rows.stream()
                        .map(ReportTotals.IncomePayerMonthRow::amount)
                        .reduce(BigDecimal.ZERO, BigDecimal::add);
        assertThat(sum)
                .isEqualByComparingTo(income(reports.byMonthAndCategory(household, range, NONE)));
        assertThat(rows.get(2).amount()).isEqualByComparingTo("2380.00");
        assertThat(rows.get(3).amount()).isEqualByComparingTo("-30.00");
        assertThat(rows.get(4).amount()).isEqualByComparingTo("20.00");

        assertThat(
                        reports.incomeByPayerAndMonth(
                                household, range, new ReportFilter(null, null, null, owner)))
                .extracting(ReportTotals.IncomePayerMonthRow::merchantKey)
                .contains("secret");
        assertThat(
                        reports.incomeByPayerAndMonth(
                                household,
                                range,
                                new ReportFilter(null, Set.of("income.dividends"), null)))
                .hasSize(1);
        assertThat(reports.incomeByPayerAndMonth(UUID.randomUUID(), range, NONE)).isEmpty();
    }

    @Test
    void anotherUsersRowsAreInvisible() {
        add(card, "-40.00", "food.groceries", "kroger");
        add(checking, "-30.00", "transfer.investment");
        recompute();
        UUID stranger = UUID.randomUUID();

        assertThat(reports.byMonthAndCategory(stranger, NOV_RANGE, NONE)).isEmpty();
        assertThat(reports.fromTransactions(stranger, NOV_RANGE, NONE)).isEmpty();
        assertThat(reports.topMerchants(stranger, NOV_RANGE, NONE, 5)).isEmpty();
        assertThat(reports.investedByMonth(stranger, NOV_RANGE, NONE)).isEmpty();
    }

    private static ReportFilter tagged(Set<UUID> tagIds, boolean untagged) {
        return new ReportFilter(null, null, null, null, tagIds, untagged);
    }

    private UUID tag(String name, UUID... transactionIds) {
        UUID tag = tags.create(household, name, "sky");
        tags.bulkUpdateTags(household, List.of(transactionIds), Set.of(tag), Set.of());
        return tag;
    }

    @Test
    void aTagNeverMakesMoneyCount() {
        UUID cad = account("CAD card", AccountKind.DEBT, "CAD");
        UUID paint = add(card, "-40.00", "shopping.home");
        UUID refund = add(card, "10.00", "shopping.home");
        UUID sold = add(checking, "25.00", "income.paycheck");
        UUID uncategorized = add(checking, "-5.00", null);
        UUID transfer = add(checking, "-500.00", "transfer.between_accounts");
        UUID pending = add(card, NOV_10, "-99.00", "shopping.home", true, null);
        UUID foreign = add(cad, "-900.00", "shopping.home");
        UUID parent = add(checking, "-100.00", "shopping.home");
        UUID line = add(checking, "-70.00", "shopping.home");
        jdbc.sql("update transactions set parent_transaction_id = :p where id = :id")
                .param("p", parent)
                .param("id", line)
                .update();
        add(card, "-1000.00", "shopping.home"); // no tag
        UUID remodel =
                tag(
                        "Remodel",
                        paint,
                        refund,
                        sold,
                        uncategorized,
                        transfer,
                        pending,
                        foreign,
                        parent,
                        line);
        recompute();
        ReportFilter filter = tagged(Set.of(remodel), false);

        var rows = reports.byMonthAndCategory(household, NOV_RANGE, filter);

        assertThat(spending(rows)).isEqualByComparingTo("105.00"); // 40 - 10 + 5 + 70
        assertThat(income(rows)).isEqualByComparingTo("25.00");
        assertThat(reports.countByMonth(household, NOV_RANGE, filter)).isEqualTo(Map.of(NOV, 5));
    }

    @Test
    void untaggedAndTagFiltersSplitTheRowsAndNeverReadMonthlyTotals() {
        UUID both = add(card, "-1.00", "food.groceries");
        UUID one = add(card, "-2.00", "food.groceries");
        add(card, "-4.00", "food.groceries");
        UUID a = tag("A", both);
        UUID b = tag("B", both, one);
        // No recompute: monthly_totals is empty, so a filtered read that used it would find
        // nothing.

        for (var expected :
                Map.of(
                                tagged(Set.of(a), false), "1.00",
                                // A row with both tags counts once.
                                tagged(Set.of(a, b), false), "3.00",
                                tagged(null, true), "4.00",
                                tagged(Set.of(a), true), "5.00")
                        .entrySet()) {
            assertThat(expected.getKey().readsMonthlyTotals()).isFalse();
            assertThat(
                            spending(
                                    reports.byMonthAndCategory(
                                            household, NOV_RANGE, expected.getKey())))
                    .as(expected.getKey().toString())
                    .isEqualByComparingTo(expected.getValue());
        }
        assertThat(NONE.readsMonthlyTotals()).isTrue();
    }

    @Test
    void aTagsSpanIsItsCountedTransactions() {
        LocalDate oct3 = LocalDate.of(2026, 10, 3);
        UUID pending = add(card, oct3.minusDays(2), "-1.00", "food.groceries", true, null);
        UUID first = add(card, oct3, "-1.00", "food.groceries", false, null);
        UUID last = add(card, "-1.00", "food.groceries");
        add(card, oct3.minusDays(1), "-1.00", "food.groceries", false, null);
        UUID trip = tag("Trip", pending, first, last);
        UUID empty = tag("Empty");
        ReportRange all = new ReportRange("custom", ReportRange.EARLIEST, NOV.atEndOfMonth());

        assertThat(reports.countedSpan(household, all, tagged(Set.of(trip), false)))
                .contains(new ReportTotals.DateSpan(oct3, NOV_10));
        assertThat(reports.countedSpan(household, all, tagged(Set.of(empty), false))).isEmpty();
        // The average window of a tag starts with the tag, not with the household's history.
        assertThat(reports.firstDate(household, tagged(Set.of(trip), false))).contains(oct3);
        assertThat(reports.firstDate(household, NONE)).contains(oct3.minusDays(1));
    }

    @Test
    void tagTotalsCountOnlySpendingTheReportCounts() {
        UUID cad = account("CAD card", AccountKind.DEBT, "CAD");
        UUID closed = account("Closed", AccountKind.CASH, "USD");
        accounts.setClosedOn(household, closed, NOV_10.minusDays(1));
        UUID paint = add(card, "-40.00", "shopping.home");
        UUID refund = add(card, "10.00", "shopping.home");
        UUID uncategorized = add(checking, "-5.00", null);
        UUID parent = add(checking, "-100.00", "shopping.home");
        UUID line = add(checking, "-70.00", "shopping.home");
        jdbc.sql("update transactions set parent_transaction_id = :p where id = :id")
                .param("p", parent)
                .param("id", line)
                .update();
        UUID remodel =
                tag(
                        "Remodel",
                        paint,
                        refund,
                        uncategorized,
                        parent,
                        line,
                        // None of these is spending the report counts.
                        add(checking, "25.00", "income.paycheck"),
                        add(checking, "-500.00", "transfer.between_accounts"),
                        add(card, NOV_10, "-99.00", "shopping.home", true, null),
                        add(cad, "-900.00", "shopping.home"),
                        add(closed, "-800.00", "shopping.home"),
                        add(card, OCT.atDay(31), "-1000.00", "shopping.home", false, null));
        UUID kitchen = tag("kitchen", paint);
        UUID bath = tag("Bath", add(card, "-40.00", "shopping.home"));
        tag(
                "Returned",
                add(card, "-3.00", "shopping.clothing"),
                add(card, "3.00", "shopping.home"));
        tag("Unused");
        add(card, "-1000.00", "shopping.home"); // no tag

        var totals = reports.tagTotals(household, NOV_RANGE, NONE);

        // 40 - 10 + 5 + 70, then the two at 40.00 by name whatever its case.
        assertThat(totals)
                .containsExactly(
                        new ReportTotals.TagSpendingTotal(
                                remodel, "Remodel", "sky", new BigDecimal("105.00"), 4),
                        new ReportTotals.TagSpendingTotal(
                                bath, "Bath", "sky", new BigDecimal("40.00"), 1),
                        new ReportTotals.TagSpendingTotal(
                                kitchen, "kitchen", "sky", new BigDecimal("40.00"), 1));
        recompute();
        assertThat(totals.getFirst().spending())
                .isEqualByComparingTo(
                        spending(
                                reports.byMonthAndCategory(
                                        household, NOV_RANGE, tagged(Set.of(remodel), false))));
        assertThat(reports.tagTotals(UUID.randomUUID(), NOV_RANGE, NONE)).isEmpty();
    }

    @Test
    void tagTotalsFollowTheView() {
        UUID member = TestOwner.addMember(jdbc, household, "member@example.com", "Sam");
        UUID secret = account("Secret", AccountKind.CASH, "USD");
        jdbc.sql(
                        "update accounts set visibility = 'private', owner_user_id = :m"
                                + " where id = :id")
                .param("m", member)
                .param("id", secret)
                .update();
        tag(
                "Trip",
                add(checking, "-10.00", "food.groceries"),
                add(secret, "-70.00", "food.groceries"));

        assertThat(reports.tagTotals(household, NOV_RANGE, NONE))
                .extracting(t -> t.spending().toPlainString())
                .containsExactly("10.00");
        for (var expected : Map.of(owner, "10.00", member, "70.00").entrySet()) {
            assertThat(
                            reports.tagTotals(
                                    household,
                                    NOV_RANGE,
                                    new ReportFilter(null, null, null, expected.getKey())))
                    .extracting(t -> t.spending().toPlainString())
                    .containsExactly(expected.getValue());
        }
    }
}
