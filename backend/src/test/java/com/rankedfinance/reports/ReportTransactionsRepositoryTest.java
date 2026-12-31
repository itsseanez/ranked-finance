package com.rankedfinance.reports;

import static org.assertj.core.api.Assertions.assertThat;

import com.rankedfinance.TestHousehold;
import com.rankedfinance.TestOwner;
import com.rankedfinance.TestcontainersConfiguration;
import com.rankedfinance.accounts.AccountKind;
import com.rankedfinance.accounts.AccountRepository;
import com.rankedfinance.accounts.NewManualAccount;
import com.rankedfinance.accounts.UpdateReminder;
import com.rankedfinance.categories.CategoryRepository;
import com.rankedfinance.categories.MonthlyTotalsRepository;
import com.rankedfinance.categories.StarterData;
import com.rankedfinance.categories.TagRepository;
import com.rankedfinance.categories.TransactionRow;
import com.rankedfinance.common.Visibility;
import com.rankedfinance.reports.ReportTransactionPage.DayTotal;
import com.rankedfinance.reports.ReportTransactionsRepository.DrillDown;
import com.rankedfinance.reports.TransactionSummary.Largest;
import com.rankedfinance.user.UserRepository;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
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
    UserRepository.class,
    ReportTotals.class,
    ReportTransactionsRepository.class,
    TagRepository.class
})
class ReportTransactionsRepositoryTest {

    static final YearMonth NOV = YearMonth.of(2026, 11);
    static final ReportRange NOV_RANGE =
            new ReportRange("last_month", NOV.atDay(1), NOV.atEndOfMonth());
    static final ReportFilter NONE = new ReportFilter(null, null, null);

    @Autowired ReportTransactionsRepository repo;
    @Autowired ReportTotals totals;
    @Autowired CategoryRepository categories;
    @Autowired StarterData starterData;
    @Autowired AccountRepository accounts;
    @Autowired TagRepository tags;
    @Autowired JdbcClient jdbc;

    UUID owner;
    UUID household;
    UUID checking;
    UUID brokerage;

    @BeforeEach
    void setUp() {
        starterData.load();
        owner = TestOwner.create(jdbc);
        household = TestOwner.householdOf(jdbc, owner);
        TestHousehold.enter(household);
        checking = account("Checking", AccountKind.CASH);
        brokerage = account("Brokerage", AccountKind.INVESTMENT);
    }

    private UUID account(String name, AccountKind kind) {
        return accounts.insertManual(
                TestOwner.householdOf(jdbc, owner),
                owner,
                new NewManualAccount(
                        name, null, null, kind, "USD", null, null, UpdateReminder.MONTHLY));
    }

    private UUID add(
            UUID accountId,
            int day,
            String amount,
            String categoryKey,
            boolean pending,
            String merchantKey) {
        return addOn(accountId, NOV.atDay(day), amount, categoryKey, pending, merchantKey);
    }

    private UUID addOn(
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

    private static final DrillDown ALL = new DrillDown(null, null, null, null, null);

    private List<TransactionRow> everyPage(ReportRange range, ReportFilter filter, DrillDown d) {
        List<TransactionRow> rows = new ArrayList<>();
        String cursor = null;
        do {
            ReportTransactionPage page = repo.page(household, owner, range, filter, d, cursor, 2);
            rows.addAll(page.items());
            cursor = page.next();
        } while (cursor != null);
        return rows;
    }

    private static BigDecimal sum(List<TransactionRow> rows) {
        return rows.stream()
                .map(r -> new BigDecimal(r.amount()))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    @Test
    void drillDownTotalsMatchReportTotals() {
        for (int day = 1; day <= 7; day++) {
            add(checking, day, "-" + (10 + day) + ".25", "food.groceries", false, "TRADER");
        }
        add(checking, 8, "-5.00", "food.restaurants", false, "CAFE");
        add(checking, 9, "-9.00", null, false, "MYSTERY");
        add(checking, 9, "4.00", "food.groceries", false, "TRADER"); // refund

        BigDecimal reported =
                totals.fromTransactions(household, NOV_RANGE, NONE).stream()
                        .filter(t -> t.categoryKey().equals("food.groceries"))
                        .map(MonthCategoryTotal::amount)
                        .reduce(BigDecimal.ZERO, BigDecimal::add);

        List<TransactionRow> rows =
                everyPage(NOV_RANGE, NONE, new DrillDown("food.groceries", null, null, null, null));

        assertThat(rows).hasSize(8);
        assertThat(sum(rows)).isEqualByComparingTo(reported);
    }

    @Test
    void pagesAreStableAcrossTwoCalls() {
        for (int day = 1; day <= 5; day++) {
            add(checking, day, "-1.00", "food.groceries", false, "TRADER");
        }
        add(checking, 5, "-2.00", "food.groceries", false, "TRADER"); // same date, tie on id

        ReportTransactionPage first = repo.page(household, owner, NOV_RANGE, NONE, ALL, null, 4);
        ReportTransactionPage again = repo.page(household, owner, NOV_RANGE, NONE, ALL, null, 4);
        assertThat(again).isEqualTo(first);
        assertThat(first.items()).hasSize(4);
        assertThat(first.next()).isNotNull();

        ReportTransactionPage second =
                repo.page(household, owner, NOV_RANGE, NONE, ALL, first.next(), 4);
        assertThat(second.items()).hasSize(2);
        assertThat(second.next()).isNull();
        assertThat(second.items()).doesNotContainAnyElementsOf(first.items());
        assertThat(first.items().getFirst().date())
                .isAfterOrEqualTo(second.items().getFirst().date());
    }

    @Test
    void merchantSearchFindsBySubstring() {
        add(checking, 1, "-1.00", "food.groceries", false, "TRADER JOES");
        add(checking, 2, "-1.00", "food.groceries", false, "TRADER JOES");
        add(checking, 3, "-1.00", "food.groceries", false, "WHOLE TRADERS");
        add(checking, 4, "-1.00", "food.groceries", false, "COSTCO");
        add(checking, 5, "-1.00", "food.groceries", false, "100% FARM");

        List<ReportTransactionsRepository.MerchantOption> found =
                repo.merchants(household, null, "trader", 20);
        assertThat(found)
                .extracting(m -> m.merchantKey() + ":" + m.count())
                .containsExactly("TRADER JOES:2", "WHOLE TRADERS:1");
        assertThat(found.getFirst().merchant()).isEqualTo("TRADER JOES");

        assertThat(repo.merchants(household, null, "%", 20))
                .extracting(ReportTransactionsRepository.MerchantOption::merchantKey)
                .containsExactly("100% FARM");
        assertThat(repo.merchants(household, null, "  ", 20)).hasSize(4);
        assertThat(repo.merchants(household, null, "", 2)).hasSize(2);
        assertThat(repo.merchants(UUID.randomUUID(), null, "trader", 20)).isEmpty();
        // Just me: the accounts that person owns, here all of them, and nobody else's.
        assertThat(repo.merchants(household, owner, "trader", 20)).hasSize(2);
        assertThat(repo.merchants(household, UUID.randomUUID(), "trader", 20)).isEmpty();
    }

    @Test
    void pendingRowsAreNotInDrillDown() {
        add(checking, 1, "-1.00", "food.groceries", false, "TRADER");
        add(checking, 2, "-7.00", "food.groceries", true, "TRADER");

        List<TransactionRow> rows = everyPage(NOV_RANGE, NONE, ALL);
        assertThat(rows).hasSize(1);
        assertThat(rows.getFirst().pending()).isFalse();
    }

    @Test
    void groupMonthAndMerchantNarrowTheRows() {
        add(checking, 1, "-1.00", "food.groceries", false, "TRADER");
        add(checking, 2, "-2.00", "food.restaurants", false, "CAFE");
        add(checking, 3, "-4.00", "shopping.clothing", false, "SHOP");
        addOn(
                checking,
                NOV.minusMonths(1).atEndOfMonth(),
                "-8.00",
                "food.groceries",
                false,
                "TRADER");
        ReportRange twoMonths =
                new ReportRange("custom", NOV.minusMonths(1).atDay(1), NOV.atEndOfMonth());

        assertThat(everyPage(twoMonths, NONE, new DrillDown(null, "food", null, null, null)))
                .hasSize(3);
        assertThat(everyPage(twoMonths, NONE, new DrillDown(null, "food", null, NOV, null)))
                .hasSize(2);
        assertThat(everyPage(twoMonths, NONE, new DrillDown(null, null, "CAFE", null, null)))
                .hasSize(1);
        assertThat(
                        everyPage(
                                NOV_RANGE,
                                NONE,
                                new DrillDown(null, null, null, YearMonth.of(2026, 9), null)))
                .isEmpty();
    }

    @Test
    void flowsSelectIncomeSpendingAndInvested() {
        add(checking, 1, "3000.00", "income.paycheck", false, "ACME");
        add(checking, 2, "-10.00", "food.groceries", false, "TRADER");
        add(checking, 3, "-6.00", null, false, "MYSTERY");
        add(checking, 4, "-500.00", "transfer.investment", false, "VANGUARD");
        add(brokerage, 4, "-50.00", "transfer.investment", false, "VANGUARD");
        add(checking, 5, "20.00", "transfer.investment", false, "VANGUARD");

        assertThat(sum(everyPage(NOV_RANGE, NONE, new DrillDown(null, null, null, null, "income"))))
                .isEqualByComparingTo("3000.00");
        assertThat(
                        sum(
                                everyPage(
                                        NOV_RANGE,
                                        NONE,
                                        new DrillDown(null, null, null, null, "spending"))))
                .isEqualByComparingTo("-16.00");
        List<TransactionRow> invested =
                everyPage(NOV_RANGE, NONE, new DrillDown(null, null, null, null, "invested"));
        assertThat(invested).hasSize(1);
        assertThat(sum(invested)).isEqualByComparingTo("-500.00");
        assertThat(totals.investedByMonth(household, NOV_RANGE, NONE).get(NOV))
                .isEqualByComparingTo("500.00");
    }

    @Test
    void cashFlowListsInvestedOnceAndNoOtherTransfers() {
        UUID pay = add(checking, 1, "3000.00", "income.paycheck", false, "ACME");
        UUID groceries = add(checking, 2, "-40.00", "food.groceries", false, "TRADER");
        UUID uncategorized = add(checking, 3, "-9.00", null, false, "MYSTERY");
        UUID investedOut = add(checking, 4, "-500.00", "transfer.investment", false, "VANGUARD");
        add(brokerage, 4, "500.00", "transfer.investment", false, "VANGUARD");
        add(checking, 5, "-200.00", "transfer.card_payment", false, "CHASE");

        List<TransactionRow> rows =
                everyPage(NOV_RANGE, NONE, new DrillDown(null, null, null, null, "cash_flow"));

        assertThat(rows)
                .extracting(TransactionRow::id)
                .containsExactlyInAnyOrder(pay, groceries, uncategorized, investedOut);
    }

    @Test
    void incomeSpendingExcludesInvestedAndOtherTransfers() {
        UUID pay = add(checking, 1, "3000.00", "income.paycheck", false, "ACME");
        UUID groceries = add(checking, 2, "-40.00", "food.groceries", false, "TRADER");
        UUID uncategorized = add(checking, 3, "-9.00", null, false, "MYSTERY");
        add(checking, 4, "-500.00", "transfer.investment", false, "VANGUARD");
        add(brokerage, 4, "500.00", "transfer.investment", false, "VANGUARD");
        add(checking, 5, "-200.00", "transfer.card_payment", false, "CHASE");

        List<TransactionRow> rows =
                everyPage(
                        NOV_RANGE, NONE, new DrillDown(null, null, null, null, "income_spending"));

        assertThat(rows)
                .extracting(TransactionRow::id)
                .containsExactlyInAnyOrder(pay, groceries, uncategorized);
    }

    @Test
    void aDaySplitAcrossPagesHasItsWholeTotalOnBoth() {
        add(checking, 5, "-10.00", "food.groceries", false, "TRADER");
        add(checking, 5, "-20.00", "food.restaurants", false, "CAFE");
        add(checking, 5, "5.00", "food.groceries", false, "TRADER");

        ReportTransactionPage first = repo.page(household, owner, NOV_RANGE, NONE, ALL, null, 2);
        ReportTransactionPage second =
                repo.page(household, owner, NOV_RANGE, NONE, ALL, first.next(), 2);

        assertThat(first.items()).hasSize(2);
        assertThat(second.items()).hasSize(1);
        assertThat(first.days()).containsExactly(new DayTotal(NOV.atDay(5), "-25.00"));
        assertThat(second.days()).containsExactly(new DayTotal(NOV.atDay(5), "-25.00"));
    }

    @Test
    void dayTotalsFollowTheNarrowing() {
        add(checking, 5, "-10.00", "food.groceries", false, "TRADER");
        add(checking, 5, "-900.00", "housing.rent", false, "LANDLORD");

        ReportTransactionPage page =
                repo.page(
                        household,
                        owner,
                        NOV_RANGE,
                        NONE,
                        new DrillDown(null, "food", null, null, null),
                        null,
                        50);

        assertThat(page.days()).containsExactly(new DayTotal(NOV.atDay(5), "-10.00"));
    }

    @Test
    void dayTotalsNeverCountAnotherPersonsPrivateAccount() {
        UUID other = TestOwner.addMember(jdbc, household, "member@example.com", "Member");
        UUID secret =
                accounts.insertManual(
                        household,
                        other,
                        new NewManualAccount(
                                "Secret",
                                null,
                                null,
                                AccountKind.CASH,
                                "USD",
                                null,
                                null,
                                UpdateReminder.NEVER,
                                null,
                                Visibility.PRIVATE));
        UUID sharedRow = add(checking, 5, "-10.00", "food.groceries", false, "TRADER");
        add(secret, 5, "-999.00", "food.groceries", false, "SECRET");

        for (ReportFilter filter : List.of(NONE, new ReportFilter(null, null, null, owner))) {
            ReportTransactionPage page =
                    repo.page(household, owner, NOV_RANGE, filter, ALL, null, 50);
            assertThat(page.items()).extracting(TransactionRow::id).containsExactly(sharedRow);
            assertThat(page.days()).containsExactly(new DayTotal(NOV.atDay(5), "-10.00"));
        }
    }

    @Test
    void summaryDescribesTheListedRows() {
        UUID pay = add(checking, 1, "3000.00", "income.paycheck", false, "ACME");
        add(checking, 2, "-40.00", "food.groceries", false, "TRADER");
        add(checking, 3, "-60.01", "food.groceries", false, "TRADER");
        add(checking, 4, "-500.00", "transfer.investment", false, "VANGUARD");
        add(brokerage, 4, "500.00", "transfer.investment", false, "VANGUARD");
        DrillDown cashFlow = new DrillDown(null, null, null, null, "cash_flow");

        TransactionSummary summary = repo.summary(household, NOV_RANGE, NONE, cashFlow);

        assertThat(summary.count())
                .isEqualTo(everyPage(NOV_RANGE, NONE, cashFlow).size())
                .isEqualTo(4);
        assertThat(summary.largest()).isEqualTo(new Largest(pay, "ACME", NOV.atDay(1), "3000.00"));
        // 3600.01 / 4 = 900.0025 -> 900.00 HALF_UP.
        assertThat(summary.average()).isEqualTo("900.00");
        assertThat(summary.income()).isEqualTo("3000.00");
        assertThat(summary.spending()).isEqualTo("100.01");
        assertThat(summary.invested()).isEqualTo("500.00");

        // Tie on absolute amount: newest date wins, then highest id, with description fallback.
        UUID earlier = add(checking, 10, "-4000.00", "housing.rent", false, null);
        UUID a = add(checking, 12, "-4000.00", "housing.rent", false, null);
        UUID b = add(checking, 12, "4000.00", "income.paycheck", false, null);
        // Postgres orders UUIDs unsigned (matching lowercase hex); Java's UUID.compareTo is signed.
        UUID expectedWinner = a.toString().compareTo(b.toString()) > 0 ? a : b;
        assertThat(earlier).isNotEqualTo(expectedWinner);
        TransactionSummary tied = repo.summary(household, NOV_RANGE, NONE, cashFlow);
        assertThat(tied.largest().id()).isEqualTo(expectedWinner);
        assertThat(tied.largest().merchant()).isEqualTo("x");
        assertThat(tied.largest().date()).isEqualTo(NOV.atDay(12));
    }

    @Test
    void aRefundLowersTotalSpending() {
        add(checking, 5, "20.00", "food.groceries", false, "TRADER");

        TransactionSummary summary =
                repo.summary(
                        household,
                        NOV_RANGE,
                        NONE,
                        new DrillDown(null, null, null, null, "spending"));

        assertThat(summary.count()).isEqualTo(1);
        assertThat(summary.spending()).isEqualTo("-20.00");
        assertThat(summary.income()).isEqualTo("0.00");
        assertThat(summary.invested()).isEqualTo("0.00");
        assertThat(summary.average()).isEqualTo("20.00");
    }

    @Test
    void summaryLeavesOutPendingRows() {
        add(checking, 5, "-10.00", "food.groceries", false, "TRADER");
        add(checking, 6, "-75.00", "food.groceries", true, "TRADER");

        TransactionSummary summary =
                repo.summary(
                        household,
                        NOV_RANGE,
                        NONE,
                        new DrillDown(null, null, null, null, "cash_flow"));

        assertThat(summary.count()).isEqualTo(1);
        assertThat(summary.spending()).isEqualTo("10.00");
        assertThat(summary.average()).isEqualTo("10.00");
        assertThat(summary.largest().amount()).isEqualTo("-10.00");
    }

    @Test
    void anEmptySummaryHasNoLargestOrAverage() {
        TransactionSummary summary =
                repo.summary(
                        household,
                        NOV_RANGE,
                        NONE,
                        new DrillDown(null, null, null, null, "cash_flow"));

        assertThat(summary.count()).isZero();
        assertThat(summary.largest()).isNull();
        assertThat(summary.average()).isNull();
        assertThat(summary.income()).isEqualTo("0.00");
        assertThat(summary.spending()).isEqualTo("0.00");
        assertThat(summary.invested()).isEqualTo("0.00");
    }

    @Test
    void summaryNeverCountsAnotherPersonsPrivateAccount() {
        UUID other = TestOwner.addMember(jdbc, household, "member@example.com", "Member");
        UUID secret =
                accounts.insertManual(
                        household,
                        other,
                        new NewManualAccount(
                                "Secret",
                                null,
                                null,
                                AccountKind.CASH,
                                "USD",
                                null,
                                null,
                                UpdateReminder.NEVER,
                                null,
                                Visibility.PRIVATE));
        add(checking, 5, "-10.00", "food.groceries", false, "TRADER");
        add(secret, 5, "-999.00", "food.groceries", false, "SECRET");

        DrillDown cashFlow = new DrillDown(null, null, null, null, "cash_flow");
        for (ReportFilter filter : List.of(NONE, new ReportFilter(null, null, null, owner))) {
            TransactionSummary summary = repo.summary(household, NOV_RANGE, filter, cashFlow);
            assertThat(summary.count()).isEqualTo(1);
            assertThat(summary.spending()).isEqualTo("10.00");
            assertThat(summary.largest().amount()).isEqualTo("-10.00");
        }
    }

    @Test
    void reportFilterAppliesToTheDrillDown() {
        add(checking, 1, "-1.00", "food.groceries", false, "TRADER");
        add(checking, 2, "-2.00", "food.groceries", false, "COSTCO");
        ReportFilter costco = new ReportFilter(null, null, java.util.Set.of("COSTCO"));
        assertThat(everyPage(NOV_RANGE, costco, ALL)).hasSize(1);
    }

    @Test
    void noMerchantNarrowsToBlankAndNullMerchantRowsAndUpdatesDayTotalsAndSummary() {
        UUID other = TestOwner.addMember(jdbc, household, "member@example.com", "Member");
        UUID secret =
                accounts.insertManual(
                        household,
                        other,
                        new NewManualAccount(
                                "Secret",
                                null,
                                null,
                                AccountKind.CASH,
                                "USD",
                                null,
                                null,
                                UpdateReminder.NEVER,
                                null,
                                Visibility.PRIVATE));
        add(checking, 1, "3000.00", "income.paycheck", false, "ACME");
        UUID noKey = add(checking, 5, "25.00", "income.interest", false, null);
        UUID blankKey = add(checking, 5, "10.00", "income.dividends", false, "   ");
        add(checking, 5, "-40.00", "food.groceries", false, null); // spending, not income
        add(secret, 5, "999.00", "income.other", false, null); // other person's private

        DrillDown noPayer = new DrillDown(null, null, null, null, "income", true);

        ReportTransactionPage page =
                repo.page(household, owner, NOV_RANGE, NONE, noPayer, null, 50);
        assertThat(page.items())
                .extracting(TransactionRow::id)
                .containsExactlyInAnyOrder(noKey, blankKey);
        assertThat(page.days()).containsExactly(new DayTotal(NOV.atDay(5), "35.00"));

        TransactionSummary summary = repo.summary(household, NOV_RANGE, NONE, noPayer);
        assertThat(summary.count()).isEqualTo(2);
        assertThat(summary.income()).isEqualTo("35.00");
        assertThat(summary.spending()).isEqualTo("0.00");
        assertThat(summary.largest().id()).isEqualTo(noKey);

        // Stranger sees nothing.
        assertThat(repo.page(UUID.randomUUID(), owner, NOV_RANGE, NONE, noPayer, null, 50).items())
                .isEmpty();
        assertThat(repo.summary(UUID.randomUUID(), NOV_RANGE, NONE, noPayer).count()).isZero();
    }

    @Test
    void unknownFlowIsRejected() {
        for (String bad : List.of("spend", "Income")) {
            org.assertj.core.api.Assertions.assertThatThrownBy(
                            () ->
                                    repo.page(
                                            household,
                                            owner,
                                            NOV_RANGE,
                                            NONE,
                                            new DrillDown(null, null, null, null, bad),
                                            null,
                                            10))
                    .isInstanceOfSatisfying(
                            com.rankedfinance.errors.ApiException.class,
                            e -> assertThat(e.fieldErrors().getFirst().field()).isEqualTo("flow"));
        }
    }

    @Test
    void pagesNeverShowAnotherUsersRows() {
        // v1 allows one user row (users_single_owner), so "another user" is an id with no rows,
        // asking for exactly the owner's category, merchant and date.
        add(checking, 10, "-1.00", "food.groceries", false, "KROGER");
        UUID stranger = UUID.randomUUID();
        ReportFilter groceries = new ReportFilter(null, Set.of("food.groceries"), null);
        ReportFilter kroger = new ReportFilter(null, null, Set.of("KROGER"));

        for (DrillDown d :
                List.of(
                        ALL,
                        new DrillDown("food.groceries", null, null, null, null),
                        new DrillDown(null, "food", null, NOV, null),
                        new DrillDown(null, null, "KROGER", null, null),
                        new DrillDown(null, null, null, null, "spending"))) {
            for (ReportFilter f : List.of(NONE, groceries, kroger)) {
                assertThat(repo.page(stranger, owner, NOV_RANGE, f, d, null, 50).items())
                        .as(d + " " + f)
                        .isEmpty();
                assertThat(everyPage(NOV_RANGE, f, d)).as("owner " + d + " " + f).hasSize(1);
            }
        }
    }

    @Test
    void theTagFilterNarrowsTheListAndSummaryToTheSameRows() {
        UUID desk = add(checking, 3, "-40.00", "shopping.home", false, "DESKS");
        UUID sale = add(checking, 4, "15.00", "income.paycheck", false, "BUYER");
        UUID pending = add(checking, 5, "-9.00", "shopping.home", true, "DESKS");
        UUID plain = add(checking, 6, "-7.00", "food.groceries", false, "TRADER");
        UUID tag = tags.create(household, "Office", "teal");
        tags.bulkUpdateTags(household, List.of(desk, sale, pending), Set.of(tag), Set.of());
        ReportFilter office = new ReportFilter(null, null, null, null, Set.of(tag), false);
        ReportFilter untagged = new ReportFilter(null, null, null, null, null, true);

        List<TransactionRow> rows = everyPage(NOV_RANGE, office, ALL);
        assertThat(rows).extracting(TransactionRow::id).containsExactly(sale, desk);
        assertThat(rows.getFirst().tags()).extracting(c -> c.name()).containsExactly("Office");
        TransactionSummary summary = repo.summary(household, NOV_RANGE, office, ALL);
        assertThat(summary.count()).isEqualTo(2);
        assertThat(summary.spending()).isEqualTo("40.00");
        assertThat(summary.income()).isEqualTo("15.00");
        assertThat(everyPage(NOV_RANGE, untagged, ALL))
                .extracting(TransactionRow::id)
                .containsExactly(plain);
    }

    @Test
    void largestSpendingIsTheBiggestPurchasesFirst() {
        UUID rent = add(checking, 1, "-900.00", "housing.rent", false, "LANDLORD");
        UUID older = add(checking, 2, "-50.00", "food.groceries", false, "TRADER");
        UUID newer = add(checking, 3, "-50.00", "food.groceries", false, "TRADER");
        UUID unknown = add(checking, 4, "-20.00", null, false, "MYSTERY");
        add(checking, 5, "-1.00", "food.groceries", false, "TRADER"); // past the limit
        // None of these is a purchase: a refund, a transfer, money invested, a pending row, income
        // taken back, and one the month before.
        add(checking, 6, "5000.00", "shopping.home", false, "DESKS");
        add(checking, 7, "-6000.00", "transfer.between_accounts", false, null);
        add(checking, 8, "-7000.00", "transfer.investment", false, null);
        add(checking, 9, "-8000.00", "food.groceries", true, "TRADER");
        add(checking, 10, "-300.00", "income.paycheck", false, "ACME");
        addOn(checking, NOV.atDay(1).minusDays(1), "-9000.00", "housing.rent", false, "LANDLORD");
        UUID tag = tags.create(household, "Home", "teal");
        tags.bulkUpdateTags(household, List.of(rent), Set.of(tag), Set.of());

        List<TransactionRow> rows = repo.largestSpending(household, owner, NOV_RANGE, NONE, 4);

        assertThat(rows)
                .extracting(TransactionRow::id)
                .containsExactly(rent, newer, older, unknown);
        assertThat(rows.getFirst().tags()).extracting(c -> c.name()).containsExactly("Home");
        assertThat(rows.get(1).tags()).isEmpty();
        assertThat(rows.getFirst().amount()).isEqualTo("-900.00");
        assertThat(repo.largestSpending(UUID.randomUUID(), owner, NOV_RANGE, NONE, 4)).isEmpty();
    }

    @Test
    void largestSpendingFollowsTheView() {
        UUID member = TestOwner.addMember(jdbc, household, "member@example.com", "Sam");
        UUID secret = account("Secret", AccountKind.CASH);
        jdbc.sql(
                        "update accounts set visibility = 'private', owner_user_id = :m"
                                + " where id = :id")
                .param("m", member)
                .param("id", secret)
                .update();
        UUID shared = add(checking, 1, "-10.00", "food.groceries", false, "TRADER");
        UUID hidden = add(secret, 2, "-70.00", "food.groceries", false, "SECRET SHOP");

        for (UUID viewer : List.of(owner, member)) {
            assertThat(repo.largestSpending(household, viewer, NOV_RANGE, NONE, 10))
                    .extracting(TransactionRow::id)
                    .containsExactly(shared);
        }
        assertThat(
                        repo.largestSpending(
                                household,
                                member,
                                NOV_RANGE,
                                new ReportFilter(null, null, null, member),
                                10))
                .extracting(TransactionRow::id)
                .containsExactly(hidden);
        assertThat(
                        repo.largestSpending(
                                household,
                                owner,
                                NOV_RANGE,
                                new ReportFilter(null, null, null, owner),
                                10))
                .extracting(TransactionRow::id)
                .containsExactly(shared);
    }
}
