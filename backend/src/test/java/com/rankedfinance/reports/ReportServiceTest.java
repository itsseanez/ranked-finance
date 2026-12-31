package com.rankedfinance.reports;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.rankedfinance.FixedClock;
import com.rankedfinance.TestDatabase;
import com.rankedfinance.TestHousehold;
import com.rankedfinance.TestOwner;
import com.rankedfinance.TestcontainersConfiguration;
import com.rankedfinance.accounts.AccountKind;
import com.rankedfinance.accounts.AccountRepository;
import com.rankedfinance.accounts.NewManualAccount;
import com.rankedfinance.accounts.UpdateReminder;
import com.rankedfinance.categories.CategoryRepository;
import com.rankedfinance.categories.MonthlyTotalsRepository;
import com.rankedfinance.categories.TagRepository;
import com.rankedfinance.categories.TagService;
import com.rankedfinance.errors.ApiException;
import com.rankedfinance.networth.NetWorthRepository;
import com.rankedfinance.ranks.RankRepository;
import com.rankedfinance.user.CurrentUser;
import com.rankedfinance.user.HouseholdRepository;
import com.rankedfinance.user.Role;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;

// Against real Postgres: the report reads totals, merchants, net worth and rank history together.
@SpringBootTest
@Import({TestcontainersConfiguration.class, FixedClock.class})
class ReportServiceTest {

    static final ReportFilter NONE = new ReportFilter(null, null, null);

    @Autowired ReportService service;
    @Autowired JdbcClient jdbc;
    @Autowired HouseholdRepository households;
    @Autowired AccountRepository accounts;
    @Autowired CategoryRepository categories;
    @Autowired MonthlyTotalsRepository monthlyTotals;
    @Autowired Clock clock;
    @Autowired ReportTotals totals;
    @Autowired ReportTransactionsRepository transactions;
    @Autowired NetWorthRepository netWorth;
    @Autowired RankRepository ranks;
    @Autowired TagService tags;
    @Autowired TagRepository tagRepository;

    UUID ownerId;
    UUID household;
    UUID checking;
    UUID card;

    @BeforeEach
    void setUp() {
        ownerId = TestOwner.create(jdbc);
        household = TestOwner.householdOf(jdbc, ownerId);
        TestHousehold.enter(household);
        checking = account("Checking", AccountKind.CASH, "2500.00");
        card = account("Card", AccountKind.DEBT, "400.00");
    }

    @AfterEach
    void cleanUp() {
        TestDatabase.deleteAllRows(jdbc);
    }

    private LocalDate today() {
        return LocalDate.now(clock.withZone(households.timeZone(household)));
    }

    private UUID account(String name, AccountKind kind, String balance) {
        UUID id =
                accounts.insertManual(
                        TestOwner.householdOf(jdbc, ownerId),
                        ownerId,
                        new NewManualAccount(
                                name,
                                null,
                                null,
                                kind,
                                "USD",
                                kind == AccountKind.DEBT ? new BigDecimal("5.000") : null,
                                null,
                                UpdateReminder.MONTHLY));
        accounts.upsertSnapshot(
                TestOwner.householdOf(jdbc, ownerId), id, today(), new BigDecimal(balance));
        return id;
    }

    private void add(
            UUID accountId, LocalDate date, String amount, String category, String merchant) {
        UUID id = UUID.randomUUID();
        jdbc.sql(
                        """
                        insert into transactions (id, household_id, account_id, provider_transaction_id,
                          date, amount, currency, pending, description, category_id,
                          merchant, merchant_key)
                        values (:id, (select household_id from accounts where id = :a), :a, :p, :date, :amount, 'USD', false, 'x', :c,
                          :merchant, :mk)
                        """)
                .param("id", id)
                .param("a", accountId)
                .param("p", id.toString())
                .param("date", date)
                .param("amount", new BigDecimal(amount))
                .param("c", categories.findByKey(category).orElseThrow().id())
                .param("merchant", merchant)
                .param("mk", merchant == null ? null : merchant.toUpperCase())
                .update();
    }

    /** Three months of pay, groceries, dinners, a refund, a card payment, and investing. */
    private void threeMonths() {
        YearMonth thisMonth = YearMonth.from(today());
        Set<YearMonth> months = new HashSet<>();
        for (int i = 1; i <= 3; i++) {
            YearMonth m = thisMonth.minusMonths(i);
            add(checking, m.atDay(1), "3000.00", "income.paycheck", "Acme Payroll");
            add(checking, m.atDay(3), "12.34", "income.interest", null);
            add(checking, m.atDay(5), "-450.10", "food.groceries", "Safeway");
            add(card, m.atDay(8), "-80.25", "food.restaurants", "Bistro");
            add(card, m.atDay(9), "20.00", "food.restaurants", "Bistro");
            add(checking, m.atDay(10), "-1200.00", "housing.rent", "Landlord");
            add(checking, m.atDay(12), "-300.00", "transfer.investment", null);
            add(checking, m.atDay(15), "-500.00", "transfer.card_payment", null);
            months.add(m);
        }
        monthlyTotals.recompute(TestOwner.householdOf(jdbc, ownerId), months);
    }

    @Test
    void aRangeBeforeAnyDataIsEmptyNotAnError() {
        threeMonths();
        ReportRange range = ReportRange.parse("custom:2020-01-01..2020-03-31", today());

        ReportResponse report = service.report(household, range, NONE);

        assertThat(report.from()).isEqualTo(LocalDate.of(2020, 1, 1));
        assertThat(report.currency()).isEqualTo("USD");
        assertThat(report.cashFlow().noIncome()).isTrue();
        assertThat(report.cashFlow().sources()).isEmpty();
        assertThat(report.cashFlow().uses()).isEmpty();
        assertThat(report.cashFlow().spending()).isEqualTo("0.00");
        assertThat(report.spending().groups()).isEmpty();
        assertThat(report.spending().topMerchants()).isEmpty();
        assertThat(report.spending().total()).isEqualTo("0.00");
        assertThat(report.spending().monthlyAverage()).isNull();
        assertThat(report.incomeSpending().noIncome()).isTrue();
        assertThat(report.incomeSpending().months()).hasSize(3);
        assertThat(report.incomeSpending().months().get(0).spending()).isEqualTo("0.00");
        assertThat(report.income().total()).isEqualTo("0.00");
        assertThat(report.income().byCategory()).isEmpty();
        assertThat(report.income().byPayer()).isEmpty();
        assertThat(report.netWorth().points()).isEmpty();
        assertThat(report.rank().changes()).isEmpty();
    }

    @Test
    void reportSectionsAgreeWithEachOther() {
        threeMonths();
        ReportRange range = ReportRange.parse("last_12_months", today());

        for (ReportFilter filter :
                new ReportFilter[] {NONE, new ReportFilter(Set.of(card), null, null)}) {
            ReportResponse report = service.report(household, range, filter);

            BigDecimal byMonth =
                    report.incomeSpending().months().stream()
                            .map(m -> new BigDecimal(m.spending()))
                            .reduce(BigDecimal.ZERO, BigDecimal::add);
            assertThat(report.cashFlow().spending()).isEqualTo(report.spending().total());
            assertThat(new BigDecimal(report.spending().total())).isEqualByComparingTo(byMonth);
        }

        ReportResponse all = service.report(household, range, NONE);
        // Three months of 450.10 groceries, 60.25 dinners net of the refund, and 1,200.00 rent.
        assertThat(all.spending().total()).isEqualTo("5131.05");
        assertThat(all.cashFlow().income()).isEqualTo("9037.02");
        assertThat(all.income().total()).isEqualTo("9037.02");
        assertThat(all.cashFlow().invested()).isEqualTo("900.00");
        assertThat(all.spending().topMerchants().get(0).merchant()).isEqualTo("Landlord");
        // Twelve months in the range, but only three of history: the average is over three.
        assertThat(all.spending().monthlyAverage()).isEqualTo("1710.35");
        assertThat(all.incomeSpending().months()).hasSize(12);
        assertThat(all.netWorth().points()).isEmpty(); // snapshots are today, after the range
    }

    @Test
    void aMerchantFilterThatNoLongerMatchesIsAnEmptyReportNotAnError() {
        // A saved report can keep a merchant whose transactions are gone (its account deleted).
        threeMonths();
        ReportRange range = ReportRange.parse("last_12_months", today());

        ReportFilter filter =
                service.filter(
                        new CurrentUser(ownerId, household, Role.ADMIN),
                        null,
                        null,
                        null,
                        List.of(" GONE "),
                        null,
                        null);
        ReportResponse report = service.report(household, range, filter);

        assertThat(filter.merchantKeys()).containsExactly("GONE");
        assertThat(report.cashFlow().spending()).isEqualTo("0.00");
        assertThat(report.cashFlow().income()).isEqualTo("0.00");
        assertThat(report.income().total()).isEqualTo("0.00");
        assertThat(report.income().byCategory()).isEmpty();
        assertThat(report.income().byPayer()).isEmpty();
        assertThat(report.spending().groups()).isEmpty();
        assertThat(report.spending().topMerchants()).isEmpty();
        assertThat(report.spending().total()).isEqualTo("0.00");
    }

    @Test
    void thisMonthIsTheOwnersMonthNotTheServers() {
        households.setTimeZone(household, "America/Los_Angeles");
        // 03:00 UTC on Dec 1 is still 19:00 on Nov 30 in Los Angeles.
        Clock earlyDecemberUtc = Clock.fixed(Instant.parse("2026-12-01T03:00:00Z"), ZoneOffset.UTC);
        ReportService atThatMoment =
                new ReportService(
                        null, null, null, null, null, null, households, null, earlyDecemberUtc);

        ReportRange range = atThatMoment.range(household, "this_month");

        assertThat(range.from()).isEqualTo(LocalDate.of(2026, 11, 1));
        assertThat(range.to()).isEqualTo(LocalDate.of(2026, 11, 30));
    }

    @Test
    void lateOnNewYearsEveInVancouverIsStillDecemberAndQ4() {
        households.setTimeZone(household, "America/Vancouver");
        // Built from the local time, not a UTC instant: the zone's offset rules can change (the
        // JDK's time zone data decides it), but 23:30 on Dec 31 in Vancouver is already Jan 1 in
        // UTC.
        Instant lateNewYearsEve =
                ZonedDateTime.of(2026, 12, 31, 23, 30, 0, 0, ZoneId.of("America/Vancouver"))
                        .toInstant();
        assertThat(LocalDate.ofInstant(lateNewYearsEve, ZoneOffset.UTC))
                .isEqualTo(LocalDate.of(2027, 1, 1));
        Clock newYearUtc = Clock.fixed(lateNewYearsEve, ZoneOffset.UTC);
        ReportService atThatMoment =
                new ReportService(null, null, null, null, null, null, households, null, newYearUtc);

        assertThat(atThatMoment.today(household)).isEqualTo(LocalDate.of(2026, 12, 31));

        ReportRange month = atThatMoment.range(household, "this_month");
        assertThat(month.from()).isEqualTo(LocalDate.of(2026, 12, 1));
        assertThat(month.to()).isEqualTo(LocalDate.of(2026, 12, 31));

        ReportRange quarter = atThatMoment.range(household, "this_quarter");
        assertThat(quarter.from()).isEqualTo(LocalDate.of(2026, 10, 1));
        assertThat(quarter.to()).isEqualTo(LocalDate.of(2026, 12, 31));

        // January is still the future there.
        assertThatThrownBy(() -> atThatMoment.range(household, "month:2027-01"))
                .isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> atThatMoment.range(household, "quarter:2027-Q1"))
                .isInstanceOf(ApiException.class);
    }

    @Test
    void aPartialFirstMonthOfHistoryIsLeftOutOfTheAverage() {
        threeMonths();
        // History starts mid-month four months ago: that month only has a few days of data.
        YearMonth partial = YearMonth.from(today()).minusMonths(4);
        add(card, partial.atDay(20), "-90.00", "food.groceries", "Safeway");
        monthlyTotals.recompute(TestOwner.householdOf(jdbc, ownerId), Set.of(partial));
        ReportRange range = ReportRange.parse("last_12_months", today());

        ReportResponse report = service.report(household, range, NONE);

        // Still the three full months' average, not (5131.05 + 90.00) / 4.
        assertThat(report.spending().monthlyAverage()).isEqualTo("1710.35");
        assertThat(report.spending().averageMonths()).isEqualTo(3);
    }

    @Test
    void spendingPaceComparesWithTheWholePreviousMonthAndFollowsTheFilter() {
        threeMonths(); // spending on days 5, 8, 9 (a refund) and 10 of the last three months
        YearMonth thisMonth = YearMonth.from(today());
        YearMonth lastMonth = thisMonth.minusMonths(1);

        ReportResponse.SpendingPaceView pace =
                service.report(household, ReportRange.parse("this_month", today()), NONE)
                        .spending()
                        .pace();

        assertThat(pace.period()).isEqualTo("month");
        assertThat(pace.granularity()).isEqualTo("day");
        assertThat(pace.previousFrom()).isEqualTo(lastMonth.atDay(1));
        assertThat(pace.previousTo()).isEqualTo(lastMonth.atEndOfMonth());
        assertThat(pace.points())
                .hasSize(Math.max(thisMonth.lengthOfMonth(), lastMonth.lengthOfMonth()));
        var day9 = pace.points().get(8);
        assertThat(day9.date()).isEqualTo(thisMonth.atDay(9).toString());
        assertThat(day9.previousDate()).isEqualTo(lastMonth.atDay(9).toString());
        assertThat(day9.previous()).isEqualTo("510.35"); // 450.10 + 80.25 - 20.00
        assertThat(day9.current()).isEqualTo("0.00");
        assertThat(pace.through()).isEqualTo(today().toString());
        assertThat(pace.currentToDate()).isEqualTo("0.00");
        assertThat(pace.previousAtSamePoint()).isEqualTo("1710.35");
        assertThat(pace.difference()).isEqualTo("-1710.35");

        ReportResponse.SpendingPaceView cardOnly =
                service.report(
                                household,
                                ReportRange.parse("month:" + lastMonth, today()),
                                new ReportFilter(Set.of(card), null, null))
                        .spending()
                        .pace();
        assertThat(cardOnly.currentToDate()).isEqualTo("60.25");
        assertThat(cardOnly.previousAtSamePoint()).isEqualTo("60.25");
        assertThat(cardOnly.difference()).isEqualTo("0.00");
    }

    @Test
    void spendingPaceForAYearIsMonthlyAndHasNoPreviousLineBeforeHistory() {
        threeMonths();
        YearMonth thisMonth = YearMonth.from(today());

        ReportResponse.SpendingPaceView pace =
                service.report(household, ReportRange.parse("ytd", today()), NONE)
                        .spending()
                        .pace();

        assertThat(pace.period()).isEqualTo("year");
        assertThat(pace.granularity()).isEqualTo("month");
        // With no previous line the axis still runs to December.
        assertThat(pace.points()).hasSize(12);
        assertThat(pace.points()).allSatisfy(p -> assertThat(p.previous()).isNull());
        // Last year has no transactions at all, so there is nothing to compare with.
        assertThat(pace.previousAtSamePoint()).isNull();
        assertThat(pace.difference()).isNull();
        assertThat(pace.through()).isEqualTo(thisMonth.toString());
        assertThat(pace.currentToDate()).isEqualTo("5131.05");
        assertThat(pace.currentToDate())
                .isEqualTo(
                        service.report(household, ReportRange.parse("ytd", today()), NONE)
                                .spending()
                                .total());
    }

    @Test
    void spendingPaceForAYearReadsLastYearsMonthsWhenThereIsHistory() {
        threeMonths();
        int lastYear = today().getYear() - 1;
        YearMonth march = YearMonth.of(lastYear, 3);
        YearMonth december = YearMonth.of(lastYear, 12);
        add(card, march.atDay(10), "-100.00", "food.groceries", "Safeway");
        add(card, december.atDay(2), "-40.00", "food.groceries", "Safeway");
        // Last year's same month: one day before today's day of month, one after it.
        YearMonth sameMonth = YearMonth.of(lastYear, today().getMonthValue());
        LocalDate after = sameMonth.atDay(today().getDayOfMonth()).plusDays(1);
        assertThat(after.getMonth()).isEqualTo(today().getMonth()); // the clock is mid-month
        add(card, sameMonth.atDay(1), "-5.00", "food.groceries", "Safeway");
        add(card, after, "-900.00", "food.groceries", "Safeway");
        monthlyTotals.recompute(
                TestOwner.householdOf(jdbc, ownerId), Set.of(march, sameMonth, december));

        ReportResponse.SpendingPaceView pace =
                service.report(household, ReportRange.parse("ytd", today()), NONE)
                        .spending()
                        .pace();

        assertThat(pace.previousFrom()).isEqualTo(LocalDate.of(lastYear, 1, 1));
        assertThat(pace.previousTo()).isEqualTo(LocalDate.of(lastYear, 12, 31));
        assertThat(pace.points()).hasSize(12);
        assertThat(pace.points().get(1).previous()).isEqualTo("0.00");
        assertThat(pace.points().get(2).previous()).isEqualTo("100.00");
        assertThat(pace.points().get(2).previousDate()).isEqualTo(march.toString());
        assertThat(pace.points().get(11).previous()).isEqualTo("1045.00");
        // Up to the same day last year: March, plus this month's 1st; never the 900.00 after.
        assertThat(pace.previousAtSamePoint()).isEqualTo("105.00");
        assertThat(pace.difference())
                .isEqualTo(
                        new BigDecimal(pace.currentToDate())
                                .subtract(new BigDecimal(pace.previousAtSamePoint()))
                                .toPlainString());
    }

    /** Pay, groceries, a refund, and a reversed paycheck, from years ago to this month. */
    private void yearsOfRows() {
        Set<YearMonth> months = new HashSet<>();
        for (String[] row :
                new String[][] {
                    {"2023-03-10", "-11.00", "food.groceries", "Safeway"}, // before every range
                    {"2023-03-20", "-22.50", "food.groceries", "Safeway"},
                    {"2024-02-29", "1000.00", "income.paycheck", "Acme"},
                    {"2025-07-01", "-333.33", "housing.rent", "Landlord"},
                    {"2026-01-15", "2500.00", "income.paycheck", "Acme"},
                    {"2026-10-02", "3000.00", "income.paycheck", "Acme"},
                    {"2026-10-05", "-60.10", "food.groceries", "Safeway"},
                    {"2026-10-09", "-120.00", "income.paycheck", "Acme"}, // reversed pay
                    {"2026-10-20", "95.00", "food.groceries", "Safeway"}, // refund
                    {"2026-10-31", "-500.00", "transfer.investment", "Broker"},
                    {"2026-11-03", "-80.25", "food.groceries", "Safeway"},
                    {"2026-11-27", "-9.99", "food.restaurants", "Bistro"}
                }) {
            LocalDate date = LocalDate.parse(row[0]);
            add(checking, date, row[1], row[2], row[3]);
            months.add(YearMonth.from(date));
        }
        monthlyTotals.recompute(household, months);
    }

    private void assertBucketsAddUp(String rangeKey, ReportFilter filter, String unit) {
        ReportResponse report =
                service.report(household, ReportRange.parse(rangeKey, today()), filter);
        var view = report.incomeSpending();
        List<ReportResponse.IncomeSpendingBucket> counted =
                view.buckets().stream().filter(b -> b.income() != null).toList();
        BigDecimal income = new BigDecimal(report.cashFlow().income());
        BigDecimal spending = new BigDecimal(report.cashFlow().spending());

        assertThat(view.unit()).isEqualTo(unit);
        assertThat(spending).isNotZero();
        assertThat(sum(counted.stream().map(ReportResponse.IncomeSpendingBucket::income).toList()))
                .isEqualByComparingTo(income);
        assertThat(
                        sum(
                                counted.stream()
                                        .map(ReportResponse.IncomeSpendingBucket::spending)
                                        .toList()))
                .isEqualByComparingTo(spending);
        assertThat(new BigDecimal(counted.getLast().savedSoFar()))
                .isEqualByComparingTo(income.subtract(spending));

        var incomeView = report.income();
        assertThat(incomeView.unit()).isEqualTo(unit);
        assertThat(incomeView.total()).isEqualTo(report.cashFlow().income());
        assertThat(
                        sum(
                                incomeView.byCategory().stream()
                                        .map(ReportResponse.IncomeCategoryLine::amount)
                                        .toList()))
                .isEqualByComparingTo(income);
        assertThat(
                        sum(
                                incomeView.byPayer().stream()
                                        .map(ReportResponse.IncomePayerLine::amount)
                                        .toList()))
                .isEqualByComparingTo(income);
        assertThat(
                        sum(
                                incomeView.buckets().stream()
                                        .filter(b -> b.total() != null)
                                        .map(ReportResponse.IncomeBucket::total)
                                        .toList()))
                .isEqualByComparingTo(income);
    }

    private static BigDecimal sum(List<String> amounts) {
        return amounts.stream().map(BigDecimal::new).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    @Test
    void bucketsAddUpToCashFlowForEveryUnit() {
        yearsOfRows();

        assertBucketsAddUp("last_month", NONE, "day");
        assertBucketsAddUp("this_quarter", NONE, "week");
        assertBucketsAddUp("ytd", NONE, "month");
        assertBucketsAddUp("custom:2023-03-15.." + today(), NONE, "year");
        assertBucketsAddUp("this_quarter", new ReportFilter(null, null, Set.of("SAFEWAY")), "week");
    }

    /** This month's day buckets as the household sees them at a local time in Los Angeles. */
    private List<ReportResponse.IncomeSpendingBucket> dayBucketsAt(LocalDateTime local) {
        Instant now = local.atZone(ZoneId.of("America/Los_Angeles")).toInstant();
        ReportService atThatMoment =
                new ReportService(
                        totals,
                        transactions,
                        netWorth,
                        ranks,
                        categories,
                        accounts,
                        households,
                        tags,
                        Clock.fixed(now, ZoneOffset.UTC));
        var view =
                atThatMoment
                        .report(household, atThatMoment.range(household, "this_month"), NONE)
                        .incomeSpending();
        assertThat(view.unit()).isEqualTo("day");
        return view.buckets();
    }

    @Test
    void dayBucketsTurnOverAtTheHouseholdsMidnightNotTheServers() {
        households.setTimeZone(household, "America/Los_Angeles");
        LocalDate nov14 = LocalDate.of(2026, 11, 14);
        add(checking, nov14, "1000.00", "income.paycheck", "Acme");
        add(checking, nov14, "-40.25", "food.groceries", "Safeway");
        add(checking, nov14.plusDays(1), "200.00", "income.interest", null);
        add(checking, nov14.plusDays(1), "-15.50", "food.restaurants", "Bistro");

        // Both moments are Nov 15 for a server in UTC.
        var before = dayBucketsAt(nov14.atTime(23, 30));
        var after = dayBucketsAt(nov14.plusDays(1).atTime(0, 30));

        // Index 13 is the 14th, 14 the 15th: a day still to come has no amounts.
        assertThat(before.get(13).start()).isEqualTo(nov14);
        assertThat(before.get(13).income()).isEqualTo("1000.00");
        assertThat(before.get(13).spending()).isEqualTo("40.25");
        assertThat(before.get(14).start()).isEqualTo(nov14.plusDays(1));
        assertThat(before.get(14).income()).isNull();
        assertThat(before.get(14).spending()).isNull();

        assertThat(after.get(13)).isEqualTo(before.get(13));
        assertThat(after.get(14).income()).isEqualTo("200.00");
        assertThat(after.get(14).spending()).isEqualTo("15.50");
        assertThat(after.get(15).income()).isNull();
    }

    private UUID tagMerchant(String name, String... merchantKeys) {
        UUID tag = tagRepository.create(household, name, "sky");
        List<UUID> ids =
                jdbc.sql("select id from transactions where merchant_key in (:keys)")
                        .param("keys", List.of(merchantKeys))
                        .query(UUID.class)
                        .list();
        tagRepository.bulkUpdateTags(household, ids, Set.of(tag), Set.of());
        return tag;
    }

    @Test
    void theTagPageAddsUpToTheReportWithTheSameFilter() {
        // Today is Nov 27 or 28, 2026.
        add(checking, LocalDate.of(2025, 12, 10), "-100.00", "shopping.home", "Lumber");
        add(checking, LocalDate.of(2026, 2, 3), "-30.00", "shopping.home", "Lumber");
        add(checking, LocalDate.of(2026, 2, 4), "80.00", "income.interest", "Buyer");
        add(card, LocalDate.of(2026, 11, 2), "-7.50", "food.restaurants", "Bistro");
        add(checking, LocalDate.of(2025, 11, 1), "-999.00", "shopping.home", "Other");
        UUID tag = tagMerchant("Remodel", "LUMBER", "BUYER", "BISTRO");
        CurrentUser viewer = new CurrentUser(ownerId, household, Role.ADMIN);

        TagReportResponse page = service.tagReport(viewer, null, tag);

        assertThat(page.tag().name()).isEqualTo("Remodel");
        assertThat(page.firstDate()).isEqualTo("2025-12-10");
        assertThat(page.lastDate()).isEqualTo("2026-11-02");
        assertThat(page.thisMonth())
                .isEqualTo(new TagReportResponse.TagTotals("7.50", "0.00", "-7.50", 1));
        assertThat(page.thisYear())
                .isEqualTo(new TagReportResponse.TagTotals("37.50", "80.00", "42.50", 3));
        assertThat(page.sinceFirst())
                .isEqualTo(new TagReportResponse.TagTotals("137.50", "80.00", "-57.50", 4));
        // Every month from the first to this one, the quiet ones included.
        assertThat(page.monthlyTrend()).hasSize(12);
        assertThat(page.monthlyTrend().getFirst())
                .isEqualTo(new TagReportResponse.TagMonth("2025-12", "100.00", "0.00", "-100.00"));
        assertThat(page.monthlyTrend().get(1).spending()).isEqualTo("0.00");
        assertThat(page.monthlyTrend().getLast().month()).isEqualTo("2026-11");

        // The same numbers the Reports page shows for the tag over the same dates.
        ReportFilter filter =
                service.filter(viewer, null, null, null, null, List.of(tag.toString()), null);
        ReportResponse report =
                service.report(
                        household,
                        service.range(household, "custom:2025-12-10.." + page.today()),
                        filter);
        assertThat(page.spending()).isEqualTo(report.spending());
        assertThat(page.income()).isEqualTo(report.income());
        assertThat(report.cashFlow().spending()).isEqualTo("137.50");
        assertThat(page.spending().topMerchants().getFirst().spending()).isEqualTo("130.00");
    }

    @Test
    void aTagWithNothingCountedIsEmptyAndTheCsvStillOpens() {
        UUID tag = tagRepository.create(household, "Empty", "sky");
        CurrentUser viewer = new CurrentUser(ownerId, household, Role.ADMIN);

        TagReportResponse page = service.tagReport(viewer, null, tag);

        assertThat(page.firstDate()).isNull();
        assertThat(page.monthlyTrend()).isEmpty();
        assertThat(page.sinceFirst())
                .isEqualTo(new TagReportResponse.TagTotals("0.00", "0.00", "0.00", 0));
        assertThat(ReportCsv.ofTag(page, service.categoryNames()))
                .isEqualTo("\uFEFFtable,key,name,spending,income,net,transactions\r\n");
    }

    @Test
    void aTagOnlyOnTransfersOrPendingIsEmptyAndEarlierTransfersDoNotStretchTheSpan() {
        add(checking, LocalDate.of(2025, 1, 5), "-500.00", "transfer.investment", "BROKER");
        UUID transferOnly = tagMerchant("Transfers", "BROKER");
        CurrentUser viewer = new CurrentUser(ownerId, household, Role.ADMIN);

        assertThat(service.tagReport(viewer, null, transferOnly).firstDate()).isNull();

        add(checking, LocalDate.of(2026, 5, 10), "-25.00", "shopping.home", "STORE");
        UUID storeId =
                jdbc.sql("select id from transactions where merchant_key = 'STORE'")
                        .query(UUID.class)
                        .single();
        tagRepository.bulkUpdateTags(household, List.of(storeId), Set.of(transferOnly), Set.of());

        TagReportResponse page = service.tagReport(viewer, null, transferOnly);
        assertThat(page.firstDate()).isEqualTo(LocalDate.of(2026, 5, 10));
        assertThat(page.lastDate()).isEqualTo(LocalDate.of(2026, 5, 10));
        assertThat(page.sinceFirst().spending()).isEqualTo("25.00");
        assertThat(page.sinceFirst().count()).isEqualTo(1);
    }

    @Test
    void theTagCsvListsMonthsAndBreakdownsAndEscapesFormulas() {
        LocalDate day = LocalDate.of(2026, 11, 2);
        add(checking, day, "-10.00", "food.restaurants", "=SUM(A1)");
        add(checking, day, "4.00", "income.interest", null);
        UUID tag = tagMerchant("Mix", "=SUM(A1)");
        UUID interest =
                jdbc.sql("select id from transactions where amount > 0").query(UUID.class).single();
        tagRepository.bulkUpdateTags(household, List.of(interest), Set.of(tag), Set.of());

        String csv =
                ReportCsv.ofTag(
                        service.tagReport(
                                new CurrentUser(ownerId, household, Role.ADMIN), null, tag),
                        service.categoryNames());

        assertThat(csv.split("\r\n"))
                .contains(
                        "month,2026-11,2026-11,10.00,4.00,-6.00,",
                        "merchant,'=SUM(A1),'=SUM(A1),10.00,,,1",
                        "income_category,income.interest,Interest,,4.00,,",
                        "payer,,No payer,,4.00,,1");
    }
}
