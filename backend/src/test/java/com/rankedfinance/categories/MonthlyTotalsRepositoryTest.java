package com.rankedfinance.categories;

import static org.assertj.core.api.Assertions.assertThat;

import com.rankedfinance.TestHousehold;
import com.rankedfinance.TestOwner;
import com.rankedfinance.TestcontainersConfiguration;
import com.rankedfinance.accounts.AccountKind;
import com.rankedfinance.accounts.AccountRepository;
import com.rankedfinance.accounts.NewManualAccount;
import com.rankedfinance.accounts.UpdateReminder;
import com.rankedfinance.categories.MonthlyTotalsRepository.MonthTotal;
import com.rankedfinance.categories.MonthlyTotalsRepository.SpendingAndIncome;
import com.rankedfinance.user.HouseholdRepository;
import com.rankedfinance.user.UserRepository;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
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
    com.rankedfinance.common.HouseholdWriteLock.class,
    TestcontainersConfiguration.class,
    MonthlyTotalsRepository.class,
    CategoryRepository.class,
    StarterData.class,
    AccountRepository.class,
    UserRepository.class
})
class MonthlyTotalsRepositoryTest {

    static final YearMonth NOV = YearMonth.of(2026, 11);
    static final LocalDate NOV_10 = LocalDate.of(2026, 11, 10);

    @Autowired MonthlyTotalsRepository totals;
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
        checking = account("Checking", AccountKind.CASH);
    }

    private UUID account(String name, AccountKind kind) {
        return account(name, kind, "USD");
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
            UUID accountId, LocalDate date, String amount, String categoryKey, boolean pending) {
        UUID id = UUID.randomUUID();
        UUID categoryId =
                categoryKey == null ? null : categories.findByKey(categoryKey).orElseThrow().id();
        jdbc.sql(
                        """
                        insert into transactions (id, household_id, account_id, provider_transaction_id,
                          date, amount, currency, pending, description, category_id)
                        values (:id, (select household_id from accounts where id = :a), :a, :p, :date, :amount, 'USD', :pending, 'x', :c)
                        """)
                .param("id", id)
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
        return add(accountId, NOV_10, amount, categoryKey, false);
    }

    private BigDecimal amountOf(String categoryKey) {
        return totals.forMonth(household, NOV).stream()
                .filter(t -> t.categoryKey().equals(categoryKey))
                .map(MonthTotal::amount)
                .findFirst()
                .orElse(null);
    }

    private void recompute() {
        totals.recompute(household, Set.of(NOV));
    }

    @Test
    void spendingIsMoneyOutInSpendingCategories() {
        add(checking, "-40.00", "food.groceries");
        add(checking, "-60.00", "food.restaurants");
        recompute();

        assertThat(totals.summary(household, NOV))
                .isEqualTo(new SpendingAndIncome(new BigDecimal("100.00"), new BigDecimal("0.00")));
        assertThat(amountOf("food.groceries")).isEqualByComparingTo("-40.00");
    }

    @Test
    void incomeIsMoneyInIncomeCategories() {
        add(checking, "2000.00", "income.paycheck");
        recompute();

        assertThat(totals.summary(household, NOV))
                .isEqualTo(
                        new SpendingAndIncome(new BigDecimal("0.00"), new BigDecimal("2000.00")));
    }

    @Test
    void refundLowersSpending() {
        add(checking, "-80.00", "shopping.clothing");
        add(checking, "30.00", "shopping.clothing");
        recompute();

        assertThat(totals.summary(household, NOV))
                .isEqualTo(new SpendingAndIncome(new BigDecimal("50.00"), new BigDecimal("0.00")));
    }

    @Test
    void pendingNeverCounts() {
        add(checking, "-40.00", "food.groceries");
        add(checking, NOV_10, "-99.00", "food.groceries", true);
        recompute();

        assertThat(totals.summary(household, NOV).spending()).isEqualByComparingTo("40.00");
    }

    @Test
    void transfersCountAsNeither() {
        add(checking, "-500.00", "transfer.between_accounts");
        add(checking, "500.00", "transfer.between_accounts");
        recompute();

        assertThat(totals.summary(household, NOV))
                .isEqualTo(new SpendingAndIncome(new BigDecimal("0.00"), new BigDecimal("0.00")));
    }

    @Test
    void splitParentIsReplacedByItsLines() {
        UUID parent = add(checking, "-100.00", "food.groceries");
        for (String[] line :
                new String[][] {{"-70.00", "food.groceries"}, {"-30.00", "shopping.home"}}) {
            UUID child = add(checking, NOV_10, line[0], line[1], false);
            jdbc.sql("update transactions set parent_transaction_id = :p where id = :id")
                    .param("p", parent)
                    .param("id", child)
                    .update();
        }
        recompute();

        assertThat(amountOf("food.groceries")).isEqualByComparingTo("-70.00");
        assertThat(amountOf("shopping.home")).isEqualByComparingTo("-30.00");
        assertThat(totals.summary(household, NOV).spending()).isEqualByComparingTo("100.00");
    }

    @Test
    void mortgagePaymentCountsOnceWhenBothSidesAreTracked() {
        UUID mortgage = account("Mortgage", AccountKind.DEBT);
        add(checking, "-1500.00", "housing.mortgage");
        add(mortgage, "1500.00", "transfer.payment_received");
        recompute();

        assertThat(totals.summary(household, NOV).spending()).isEqualByComparingTo("1500.00");
    }

    @Test
    void removedTransactionsMonthIsRecomputed() {
        add(checking, "-40.00", "food.groceries");
        UUID gone = add(checking, "-60.00", "food.restaurants");
        recompute();
        assertThat(totals.summary(household, NOV).spending()).isEqualByComparingTo("100.00");

        jdbc.sql("delete from transactions where id = :id").param("id", gone).update();
        recompute();

        assertThat(totals.summary(household, NOV).spending()).isEqualByComparingTo("40.00");
        assertThat(amountOf("food.restaurants")).isNull();
    }

    @Test
    void rowsAfterAnAccountClosedDontCount() {
        add(checking, "-40.00", "food.groceries");
        add(checking, LocalDate.of(2026, 11, 20), "-60.00", "food.groceries", false);
        jdbc.sql("update accounts set closed_on = :d where id = :id")
                .param("d", LocalDate.of(2026, 11, 15))
                .param("id", checking)
                .update();
        recompute();

        assertThat(totals.summary(household, NOV).spending()).isEqualByComparingTo("40.00");
    }

    // Money in another currency can't be added 1:1. Until currency support, an account that isn't
    // in the install's home currency is left out, as it is from net worth.
    @Test
    void anotherCurrencysPurchasesDontCount() {
        UUID cadCard = account("CAD card", AccountKind.DEBT, "CAD");
        add(checking, "-40.00", "food.groceries");
        add(cadCard, "-900.00", "food.groceries");
        add(cadCard, "-70.00", "shopping.clothing");

        recompute();

        assertThat(amountOf("food.groceries")).isEqualByComparingTo("-40.00");
        assertThat(amountOf("shopping.clothing")).isNull();
        assertThat(totals.summary(household, NOV).spending()).isEqualByComparingTo("40.00");
    }

    // Decided in M3: a possible duplicate's rows stay in, since they move to the manual account
    // on a merge.
    @Test
    void aPossibleDuplicatesRowsStillCount() {
        UUID duplicate = account("Maybe the same", AccountKind.CASH);
        jdbc.sql("update accounts set possible_duplicate_of = :o where id = :id")
                .param("o", checking)
                .param("id", duplicate)
                .update();
        add(duplicate, "-25.00", "food.groceries");

        recompute();

        assertThat(amountOf("food.groceries")).isEqualByComparingTo("-25.00");
    }

    @Test
    void theMonthsOfOtherCurrencyAccountsAreFound() {
        UUID cadCard = account("CAD card", AccountKind.DEBT, "CAD");
        add(cadCard, LocalDate.of(2026, 9, 3), "-10.00", "food.groceries", false);
        add(cadCard, LocalDate.of(2026, 9, 20), "-10.00", "food.groceries", false);
        add(cadCard, NOV_10, "-10.00", "food.groceries", false);
        add(checking, LocalDate.of(2026, 10, 5), "-10.00", "food.groceries", false);

        assertThat(totals.otherCurrencyMonths(household))
                .isEqualTo(Set.of(YearMonth.of(2026, 9), NOV));
    }

    // Totals stored before this rule counted the other currency; the startup pass rebuilds them.
    @Test
    void theStartupPassCorrectsStoredTotals() {
        UUID cadCard = account("CAD card", AccountKind.DEBT, "CAD");
        add(checking, "-40.00", "food.groceries");
        add(cadCard, "-900.00", "food.groceries");
        jdbc.sql(
                        """
                        insert into monthly_totals (household_id, month, category_id, amount)
                        values (:u, :m, (select id from categories where key = 'food.groceries'),
                                -940.00)
                        """)
                .param("u", household)
                .param("m", NOV.atDay(1))
                .update();

        new OtherCurrencyTotalsFix(totals, new HouseholdRepository(jdbc)).run();

        assertThat(amountOf("food.groceries")).isEqualByComparingTo("-40.00");
    }

    @Test
    void recomputeOnlyTouchesTheGivenMonths() {
        add(checking, "-40.00", "food.groceries");
        add(checking, LocalDate.of(2026, 10, 5), "-7.00", "food.groceries", false);
        recompute();

        assertThat(totals.summary(household, YearMonth.of(2026, 10)).spending())
                .isEqualByComparingTo("0.00");
        totals.recompute(household, Set.of(YearMonth.of(2026, 10)));
        assertThat(totals.summary(household, YearMonth.of(2026, 10)).spending())
                .isEqualByComparingTo("7.00");
        assertThat(totals.summary(household, NOV).spending()).isEqualByComparingTo("40.00");
    }

    @Test
    void aRowWithNoCategoryCountsAsUncategorized() {
        add(checking, "-12.00", null);
        recompute();

        assertThat(amountOf("uncategorized")).isEqualByComparingTo("-12.00");
    }

    @Test
    void forMonthsReadsARangeInclusiveInOneQuery() {
        add(checking, "-40.00", "food.groceries");
        add(checking, LocalDate.of(2026, 10, 5), "-7.00", "food.groceries", false);
        add(checking, LocalDate.of(2026, 9, 5), "-9.00", "food.groceries", false);
        add(checking, LocalDate.of(2026, 8, 5), "-11.00", "food.groceries", false);
        totals.recompute(
                household,
                Set.of(NOV, YearMonth.of(2026, 10), YearMonth.of(2026, 9), YearMonth.of(2026, 8)));

        var range = totals.forMonths(household, YearMonth.of(2026, 9), NOV);

        assertThat(range.keySet())
                .containsExactlyInAnyOrder(NOV, YearMonth.of(2026, 10), YearMonth.of(2026, 9));
        assertThat(range.get(YearMonth.of(2026, 10)))
                .extracting(MonthTotal::categoryKey, MonthTotal::amount)
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple(
                                "food.groceries", new BigDecimal("-7.00")));
    }

    @Test
    void forMonthsLeavesOutAnotherHouseholdsRows() {
        add(checking, "-40.00", "food.groceries");
        recompute();

        assertThat(totals.forMonths(UUID.randomUUID(), NOV, NOV)).isEmpty();
    }

    @Test
    void incomeLeavesOutInterestDividendsAndTaxRefunds() {
        add(checking, "4000.00", "income.paycheck");
        add(checking, "100.00", "income.other");
        add(checking, "9.00", "income.interest");
        add(checking, "8.00", "income.dividends");
        add(checking, "700.00", "income.tax_refund");
        add(checking, "-50.00", "food.groceries");
        recompute();

        assertThat(
                        com.rankedfinance.plan.FreeMoney.incomeByMonth(
                                totals.forMonths(household, NOV, NOV)))
                .containsOnlyKeys(NOV)
                .extractingByKey(NOV)
                .satisfies(v -> assertThat(v).isEqualByComparingTo("4100.00"));
    }

    @Test
    void anotherHouseholdsIncomeNeverCounts() {
        add(checking, "4000.00", "income.paycheck");
        recompute();

        assertThat(
                        com.rankedfinance.plan.FreeMoney.incomeByMonth(
                                totals.forMonths(UUID.randomUUID(), NOV, NOV)))
                .isEmpty();
    }

    @Test
    void emptyMonthIsZeros() {
        assertThat(totals.summary(household, NOV))
                .isEqualTo(new SpendingAndIncome(new BigDecimal("0.00"), new BigDecimal("0.00")));
    }

    @Test
    void recomputeUsesAnIndexOnTransactions() {
        for (int i = 0; i < 400; i++) {
            add(
                    checking,
                    LocalDate.of(2020 + i % 6, 1 + i % 12, 1 + i % 28),
                    "-1.00",
                    "food.groceries",
                    false);
        }
        // Enough rows that a one-month range is selective, so the date index beats the indexes
        // that only match the household.
        jdbc.sql(
                        """
                        insert into transactions (id, household_id, account_id, provider_transaction_id,
                          date, amount, currency, pending, description, category_id)
                        select gen_random_uuid(), (select household_id from accounts where id = :a), :a, 'bulk-' || n,
                          date '2020-01-01' + (n % 2200), -1, 'USD', false, 'x', null
                        from generate_series(1, 20000) n
                        """)
                .param("a", checking)
                .update();
        jdbc.sql("analyze transactions").update();
        // Tiny tables can make a seq scan the cheaper plan, so rule it out to prove the filter can
        // use an index (a function on the date column would not).
        jdbc.sql("set local enable_seqscan = off").update();

        var query =
                jdbc.sql("explain " + MonthlyTotalsRepository.insertSql(1))
                        .param("householdId", household)
                        .param("s0", java.sql.Date.valueOf("2026-11-01"))
                        .param("e0", java.sql.Date.valueOf("2026-12-01"));
        String plan = String.join("\n", query.query(String.class).list());

        // The date range itself must be in an index condition, not just the user id.
        assertThat(plan).contains("Index Cond").containsPattern("Index Cond:.*date >=");
        assertThat(plan).doesNotContain("Seq Scan on transactions t");
    }
}
