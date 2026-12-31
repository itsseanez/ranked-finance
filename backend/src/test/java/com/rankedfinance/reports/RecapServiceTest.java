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
import com.rankedfinance.categories.TransactionRow;
import com.rankedfinance.errors.ApiException;
import com.rankedfinance.networth.NetWorthRepository;
import com.rankedfinance.ranks.LegendProgress;
import com.rankedfinance.ranks.LegendProgressService;
import com.rankedfinance.ranks.Rank;
import com.rankedfinance.ranks.RankRepository;
import com.rankedfinance.ranks.RankRepository.Change;
import com.rankedfinance.reports.RecapViews.RecapNetWorthGroup;
import com.rankedfinance.reports.RecapViews.RecapTag;
import com.rankedfinance.reports.RecapsListResponse.RecapYearItem;
import com.rankedfinance.user.CurrentUser;
import com.rankedfinance.user.HouseholdRepository;
import com.rankedfinance.user.Role;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;

/** Against real Postgres. Today is Nov 27, 2026 for the household (New York). */
@SpringBootTest
@Import({TestcontainersConfiguration.class, FixedClock.class})
class RecapServiceTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 11, 27);
    private static final YearMonth FIRST = YearMonth.of(2025, 6);

    @Autowired RecapService recaps;
    @Autowired ReportService reports;
    @Autowired ReportTotals totals;
    @Autowired NetWorthRepository netWorth;
    @Autowired LegendProgressService legend;
    @Autowired RankRepository ranks;
    @Autowired AccountRepository accounts;
    @Autowired CategoryRepository categories;
    @Autowired MonthlyTotalsRepository monthlyTotals;
    @Autowired HouseholdRepository households;
    @Autowired TagRepository tags;
    @Autowired JdbcClient jdbc;

    UUID owner;
    UUID household;
    CurrentUser viewer;
    UUID checking;
    UUID card;

    @BeforeEach
    void setUp() {
        owner = TestOwner.create(jdbc);
        household = TestOwner.householdOf(jdbc, owner);
        TestHousehold.enter(household);
        viewer = new CurrentUser(owner, household, Role.ADMIN);
        checking = account("Checking", AccountKind.CASH);
        card = account("Card", AccountKind.DEBT);
    }

    @AfterEach
    void cleanUp() {
        TestDatabase.deleteAllRows(jdbc);
    }

    private UUID account(String name, AccountKind kind) {
        return accounts.insertManual(
                household,
                owner,
                new NewManualAccount(
                        name,
                        null,
                        null,
                        kind,
                        "USD",
                        kind == AccountKind.DEBT ? new BigDecimal("5.000") : null,
                        null,
                        UpdateReminder.MONTHLY));
    }

    private UUID add(UUID accountId, LocalDate date, String amount, String category) {
        UUID id = UUID.randomUUID();
        jdbc.sql(
                        """
                        insert into transactions (id, household_id, account_id,
                          provider_transaction_id, date, amount, currency, pending, description,
                          category_id, merchant, merchant_key)
                        values (:id, :h, :a, :p, :date, :amount, 'USD', false, 'x', :c, 'Shop',
                          'SHOP')
                        """)
                .param("id", id)
                .param("h", household)
                .param("a", accountId)
                .param("p", id.toString())
                .param("date", date)
                .param("amount", new BigDecimal(amount))
                .param("c", categories.findByKey(category).orElseThrow().id())
                .update();
        return id;
    }

    private void balance(UUID accountId, LocalDate date, String balance) {
        accounts.upsertSnapshot(household, accountId, date, new BigDecimal(balance));
    }

    /**
     * June 2025 to today: pay, rent, groceries that grow each month, a refund, investing, and a
     * card payment. Balances from June 15, 2025, two weeks after the first transaction.
     */
    private void eighteenMonths() {
        Set<YearMonth> months = new HashSet<>();
        int i = 0;
        for (YearMonth m = FIRST; !m.isAfter(YearMonth.from(TODAY)); m = m.plusMonths(1), i++) {
            add(checking, m.atDay(1), (3000 + 37 * i) + ".33", "income.paycheck");
            add(checking, m.atDay(2), "-1200.00", "housing.rent");
            add(card, m.atDay(5), "-" + (300 + 11 * i) + ".17", "food.groceries");
            add(card, m.atDay(6), "-80.25", "food.restaurants");
            add(card, m.atDay(7), "20.10", "food.restaurants");
            add(checking, m.atDay(8), "-250.00", "transfer.investment");
            add(checking, m.atDay(9), "-400.00", "transfer.card_payment");
            months.add(m);
            if (i > 0) {
                balance(checking, m.atDay(1), (2000 + 100 * i) + ".00");
                balance(card, m.atDay(1), (900 - 10 * i) + ".00");
            }
        }
        balance(checking, FIRST.atDay(15), "1900.00");
        balance(card, FIRST.atDay(15), "950.00");
        balance(checking, LocalDate.of(2025, 12, 31), "2650.00");
        balance(card, LocalDate.of(2025, 12, 31), "845.00");
        balance(checking, TODAY, "4000.00");
        balance(card, TODAY, "700.00");
        monthlyTotals.recompute(household, months);
    }

    private static BigDecimal d(String v) {
        return new BigDecimal(v);
    }

    // The one promise that matters most: open the same period in Reports and every number agrees.
    @Test
    void everyNumberIsTheReportsForTheSamePeriodAndView() {
        eighteenMonths();

        for (String scope : new String[] {"household", "me"}) {
            ReportFilter filter =
                    new ReportFilter(null, null, null, scope.equals("me") ? owner : null);
            for (String month : new String[] {"2025-06", "2025-12", "2026-02", "2026-10"}) {
                ReportResponse report =
                        reports.report(
                                household, reports.range(household, "month:" + month), filter);
                MonthlyRecapResponse recap = recaps.monthly(viewer, scope, month);

                assertThat(recap.from()).isEqualTo(report.from());
                assertThat(recap.to()).isEqualTo(report.to());
                assertSameTotals(recap.summary(), report);
                assertSameNetWorth(recap.netWorth(), report);
                assertThat(recap.averageMonths()).isEqualTo(report.spending().averageMonths());
                if (recap.summary().average() != null) {
                    assertThat(recap.summary().average().spending())
                            .isEqualTo(report.spending().monthlyAverage());
                }
                for (var line : recap.topCategories()) {
                    ReportResponse.SpendingLine same =
                            report.spending().groups().stream()
                                    .filter(g -> g.key().equals(line.groupKey()))
                                    .flatMap(g -> g.categories().stream())
                                    .filter(c -> c.key().equals(line.key()))
                                    .findFirst()
                                    .orElseThrow();
                    assertThat(line.amount()).isEqualTo(same.amount());
                    assertThat(line.monthlyAverage()).isEqualTo(same.monthlyAverage());
                }
            }
            for (int year : new int[] {2025, 2026}) {
                ReportResponse report =
                        reports.report(household, reports.range(household, "year:" + year), filter);
                YearlyRecapResponse recap = recaps.yearly(viewer, scope, year);

                assertThat(recap.from()).isEqualTo(report.from());
                assertThat(recap.to()).isEqualTo(report.to());
                assertSameTotals(recap.summary(), report);
                assertSameNetWorth(recap.netWorth(), report);
                assertThat(recap.groups())
                        .extracting(g -> g.key() + " " + g.amount())
                        .containsExactlyElementsOf(
                                report.spending().groups().stream()
                                        .map(g -> g.key() + " " + g.amount())
                                        .toList());
                assertThat(recap.months())
                        .extracting(m -> m.month() + m.income() + m.spending() + m.savingsRate())
                        .containsExactlyElementsOf(
                                report.incomeSpending().months().stream()
                                        .map(
                                                m ->
                                                        m.month()
                                                                + m.income()
                                                                + m.spending()
                                                                + m.savingsRate())
                                        .toList());
            }
        }
    }

    private static void assertSameTotals(RecapViews.RecapSummaryView recap, ReportResponse report) {
        assertThat(recap.income()).isEqualTo(report.cashFlow().income());
        assertThat(recap.spending()).isEqualTo(report.cashFlow().spending());
        assertThat(recap.saved()).isEqualTo(report.cashFlow().saved());
        assertThat(recap.invested()).isEqualTo(report.cashFlow().invested());
        assertThat(recap.savingsRate()).isEqualTo(report.cashFlow().savingsRate());
    }

    private static void assertSameNetWorth(
            RecapViews.RecapNetWorthView recap, ReportResponse report) {
        var points = report.netWorth().points();
        assertThat(recap.startDate()).isEqualTo(points.getFirst().date());
        assertThat(recap.startTotal()).isEqualTo(points.getFirst().total());
        assertThat(recap.endDate()).isEqualTo(points.getLast().date());
        assertThat(recap.endTotal()).isEqualTo(points.getLast().total());
        for (RecapNetWorthGroup g : recap.groups()) {
            assertThat(g.change()).isEqualTo(report.netWorth().change().get(g.group()));
        }
        assertThat(recap.groups()).hasSameSizeAs(report.netWorth().change().keySet());
    }

    @Test
    void aMonthComparesWithTheMonthBeforeAndTheAverage() {
        eighteenMonths();
        ranks.addHistory(household, FIRST.atDay(15), Optional.of(Rank.IRON), Change.STARTED, false);
        ranks.addHistory(
                household,
                LocalDate.of(2026, 10, 9),
                Optional.of(Rank.BRONZE),
                Change.EARNED,
                false);
        ranks.addHistory(
                household,
                LocalDate.of(2026, 11, 3),
                Optional.of(Rank.SILVER),
                Change.EARNED,
                false);
        ranks.saveState(household, Optional.of(Rank.SILVER), LocalDate.of(2026, 11, 3));
        UUID desk = add(card, LocalDate.of(2026, 10, 20), "-999.00", "shopping.home");
        monthlyTotals.recompute(household, Set.of(YearMonth.of(2026, 10)));
        UUID tag = tags.create(household, "Office", "teal");
        tags.bulkUpdateTags(household, List.of(desk), Set.of(tag), Set.of());

        MonthlyRecapResponse october = recaps.monthly(viewer, null, "2026-10");

        assertThat(october.previousMonth()).isEqualTo("2026-09");
        assertThat(october.nextMonth()).isNull(); // November isn't over
        // The rank at the end of October, not today's Silver.
        assertThat(october.rank().held()).isEqualTo("bronze");
        assertThat(october.rank().changes())
                .extracting(c -> c.date() + " " + c.rank() + " " + c.kind())
                .containsExactly("2026-10-09 bronze earned");
        // One month's more pay (37.00) and groceries (11.00) than September, and the desk.
        assertThat(october.summary().previous().incomeChange()).isEqualTo("37.00");
        assertThat(october.summary().previous().spendingChange()).isEqualTo("1010.00");
        assertThat(october.summary().average().months()).isEqualTo(12);
        assertThat(october.biggestChanges().getFirst().key()).isEqualTo("shopping.home");
        assertThat(october.largestTransactions())
                .extracting(TransactionRow::amount)
                .startsWith("-1200.00", "-999.00")
                .hasSize(4); // the refund, the payment, and the investing are not purchases
        assertThat(october.largestTransactions().get(1).tags())
                .extracting(t -> t.name())
                .containsExactly("Office");
        assertThat(october.tags())
                .containsExactly(new RecapTag(tag, "Office", "teal", "999.00", 1));

        MonthlyRecapResponse first = recaps.monthly(viewer, null, "2025-06");
        assertThat(first.previousMonth()).isNull();
        assertThat(first.nextMonth()).isEqualTo("2025-07");
        assertThat(first.summary().previous()).isNull();
        assertThat(first.summary().average()).isNull(); // one month is no average
        assertThat(first.biggestChanges()).isEmpty();
        assertThat(first.topCategories()).allSatisfy(c -> assertThat(c.previous()).isNull());
    }

    @Test
    void aFinishedYearComparesWithTheWholeYearBefore() {
        eighteenMonths();
        ranks.addHistory(household, FIRST.atDay(15), Optional.of(Rank.IRON), Change.STARTED, false);

        YearlyRecapResponse y = recaps.yearly(viewer, null, 2025);

        assertThat(y.yearToDate()).isFalse();
        assertThat(y.to()).isEqualTo(LocalDate.of(2025, 12, 31));
        assertThat(y.previousFrom()).isNull(); // nothing before June 2025
        assertThat(y.summary().previous()).isNull();
        assertThat(y.summary().average()).isNull();
        assertThat(y.previousYear()).isNull();
        assertThat(y.nextYear()).isEqualTo(2026);
        assertThat(y.rankAtStart()).isNull();
        assertThat(y.rank().held()).isEqualTo("iron");
        assertThat(y.months()).hasSize(12).allSatisfy(m -> assertThat(m.complete()).isTrue());
        // January to May had nothing tracked, so they link nowhere and are never the worst.
        assertThat(y.months())
                .filteredOn(YearlyRecapResponse.RecapMonth::hasRecap)
                .extracting(YearlyRecapResponse.RecapMonth::month)
                .first()
                .isEqualTo("2025-06");
        assertThat(y.worstMonth()).isGreaterThanOrEqualTo("2025-06");
        assertThat(y.bestMonth()).isNotEqualTo(y.worstMonth());
        // Net worth starts on the first day with balances, not on January 1.
        assertThat(y.netWorth().startDate()).isEqualTo(LocalDate.of(2025, 6, 15));
        // Nothing was tracked on January 1, so there is no progress to compare from.
        assertThat(y.legend().start().assets()).isNull();
        assertThat(y.legend().start().yearsCovered()).isNull();
        assertThat(y.legend().end().assets()).isEqualTo("2650.00");
        assertThat(y.legend().yearsChange()).isNull();
    }

    @Test
    void theYearSoFarComparesWithTheSameDaysLastYear() {
        eighteenMonths();
        // After today's day last year: not in the comparison.
        add(card, LocalDate.of(2025, 11, 28), "-5000.00", "shopping.home");
        monthlyTotals.recompute(household, Set.of(YearMonth.of(2025, 11)));

        YearlyRecapResponse y = recaps.yearly(viewer, "household", 2026);

        assertThat(y.yearToDate()).isTrue();
        assertThat(y.to()).isEqualTo(TODAY);
        assertThat(y.previousFrom()).isEqualTo(LocalDate.of(2025, 1, 1));
        assertThat(y.previousTo()).isEqualTo(LocalDate.of(2025, 11, 27));
        assertThat(y.previousYear()).isEqualTo(2025);
        assertThat(y.nextYear()).isNull();
        ReportResponse sameDays =
                reports.report(
                        household,
                        reports.range(household, "custom:2025-01-01..2025-11-27"),
                        new ReportFilter(null, null, null));
        assertThat(y.summary().previous().spending()).isEqualTo(sameDays.cashFlow().spending());
        assertThat(y.summary().previous().income()).isEqualTo(sameDays.cashFlow().income());
        assertThat(y.groups()).extracting(g -> g.key()).doesNotContain("shopping");
        assertThat(y.months()).hasSize(11);
        assertThat(y.months().getLast().complete()).isFalse();
        assertThat(y.bestMonth()).isNotEqualTo("2026-11");

        LegendProgress start = legend.legendProgress(household, LocalDate.of(2026, 1, 1));
        LegendProgress end = legend.legendProgress(household, TODAY);
        assertThat(y.legend().start().yearsCovered())
                .isEqualTo(start.yearsCovered().toPlainString());
        assertThat(y.legend().end().assets()).isEqualTo("4000.00");
        assertThat(d(y.legend().yearsChange()))
                .isEqualByComparingTo(end.yearsCovered().subtract(start.yearsCovered()));
        assertThat(y.legend().targetYears()).isEqualTo(end.targetYears());
    }

    @Test
    void theListRunsFromTheFirstBalanceOrTransaction() {
        assertThat(recaps.list(viewer, null).months()).isEmpty();
        assertThat(recaps.list(viewer, null).years()).isEmpty();

        balance(checking, LocalDate.of(2025, 11, 30), "10.00");
        add(checking, LocalDate.of(2026, 3, 4), "-10.00", "food.groceries");

        RecapsListResponse list = recaps.list(viewer, null);
        assertThat(list.today()).isEqualTo(TODAY);
        assertThat(list.months()).hasSize(12).startsWith("2026-10").endsWith("2025-11");
        assertThat(list.years())
                .containsExactly(new RecapYearItem(2026, true), new RecapYearItem(2025, false));
        // A month with balances and no transactions still opens.
        MonthlyRecapResponse quiet = recaps.monthly(viewer, null, "2025-11");
        assertThat(quiet.summary().spending()).isEqualTo("0.00");
        assertThat(quiet.netWorth().endTotal()).isEqualTo("10.00");
        // And one with transactions and no balances.
        assertThat(recaps.monthly(viewer, null, "2026-03").netWorth()).isNull();
    }

    @Test
    void whichRecapsAreOpenFollowsTheHouseholdsDate() {
        households.setTimeZone(household, "America/Los_Angeles");
        balance(checking, LocalDate.of(2025, 12, 1), "10.00");
        // 03:00 UTC on Feb 1 is still January 31 in Los Angeles.
        RecapService january = at("2026-02-01T03:00:00Z");
        RecapService february = at("2026-02-01T09:00:00Z");

        assertThat(january.list(viewer, null).months()).containsExactly("2025-12");
        assertThat(january.list(viewer, null).years())
                .containsExactly(new RecapYearItem(2025, false));
        assertRejected(() -> january.monthly(viewer, null, "2026-01"), "month");
        assertRejected(() -> january.yearly(viewer, null, 2026), "year");

        assertThat(february.list(viewer, null).months()).containsExactly("2026-01", "2025-12");
        assertThat(february.list(viewer, null).years())
                .containsExactly(new RecapYearItem(2026, true), new RecapYearItem(2025, false));
    }

    private RecapService at(String instant) {
        Clock clock = Clock.fixed(Instant.parse(instant), ZoneOffset.UTC);
        ReportService then =
                new ReportService(null, null, null, null, null, null, households, null, clock);
        return new RecapService(then, totals, null, netWorth, null, null, households);
    }

    @Test
    void periodsThatArentOverOrArentPeriodsAreRefused() {
        for (String month :
                new String[] {"2026-11", "2027-01", "2026-13", "2026-1", "1899-12", "soon"}) {
            assertRejected(() -> recaps.monthly(viewer, null, month), "month");
        }
        for (int year : new int[] {2027, 1899, -1, Integer.MAX_VALUE, Integer.MIN_VALUE}) {
            assertRejected(() -> recaps.yearly(viewer, null, year), "year");
        }
        // The oldest ones open, with nothing in them.
        assertThat(recaps.monthly(viewer, null, "1900-01").previousMonth()).isNull();
        assertThat(recaps.yearly(viewer, null, 1900).groups()).isEmpty();
    }

    private static void assertRejected(
            org.assertj.core.api.ThrowableAssert.ThrowingCallable call, String field) {
        assertThatThrownBy(call)
                .isInstanceOfSatisfying(
                        ApiException.class,
                        e -> assertThat(e.fieldErrors().getFirst().field()).isEqualTo(field));
    }

    @Test
    void justMeCountsYourAccountsButKeepsTheHouseholdsRankAndLegend() {
        UUID member = TestOwner.addMember(jdbc, household, "member@example.com", "Sam");
        CurrentUser sam = new CurrentUser(member, household, Role.MEMBER);
        UUID secret =
                accounts.insertManual(
                        household,
                        member,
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
                                "private"));
        LocalDate day = LocalDate.of(2026, 10, 5);
        UUID shared = add(checking, day, "-100.00", "food.groceries");
        UUID hidden = add(secret, day, "-25.00", "shopping.clothing");
        balance(checking, day, "1000.00");
        balance(secret, day, "7000.00");
        // Sam's own data starts earlier than the household's shared data.
        balance(secret, LocalDate.of(2026, 5, 5), "1.00");
        monthlyTotals.recompute(household, Set.of(YearMonth.of(2026, 10)));
        UUID tag = tags.create(household, "Trip", "sky");
        tags.bulkUpdateTags(household, List.of(shared, hidden), Set.of(tag), Set.of());
        ranks.addHistory(household, day, Optional.of(Rank.IRON), Change.STARTED, false);

        MonthlyRecapResponse ours = recaps.monthly(sam, "household", "2026-10");
        MonthlyRecapResponse mine = recaps.monthly(sam, "me", "2026-10");

        for (Map.Entry<MonthlyRecapResponse, UUID> e :
                Map.of(ours, shared, mine, hidden).entrySet()) {
            assertThat(e.getKey().largestTransactions())
                    .extracting(TransactionRow::id)
                    .containsExactly(e.getValue());
            assertThat(e.getKey().rank().held()).isEqualTo("iron");
        }
        assertThat(ours.summary().spending()).isEqualTo("100.00");
        assertThat(ours.tags().getFirst().spending()).isEqualTo("100.00");
        assertThat(ours.netWorth().endTotal()).isEqualTo("1000.00");
        assertThat(mine.summary().spending()).isEqualTo("25.00");
        assertThat(mine.tags().getFirst().spending()).isEqualTo("25.00");
        assertThat(mine.netWorth().endTotal()).isEqualTo("7000.00");
        assertThat(recaps.list(sam, "household").months()).endsWith("2026-10").hasSize(1);
        assertThat(recaps.list(sam, "me").months()).endsWith("2026-05").hasSize(6);
        // Another person's Just me never reaches the private account.
        assertThat(recaps.monthly(viewer, "me", "2026-10").summary().spending())
                .isEqualTo("100.00");

        assertThat(recaps.yearly(sam, "me", 2026).legend())
                .isEqualTo(recaps.yearly(viewer, "household", 2026).legend());
        assertThat(recaps.yearly(sam, "me", 2026).legend().end().assets()).isEqualTo("1000.00");

        CurrentUser guest = new CurrentUser(member, household, Role.GUEST);
        assertThat(recaps.monthly(guest, null, "2026-10").summary().spending()).isEqualTo("100.00");
        assertRejected(() -> recaps.list(guest, "me"), "scope");
        assertRejected(() -> recaps.monthly(guest, "me", "2026-10"), "scope");
        assertRejected(() -> recaps.yearly(guest, "me", 2026), "scope");
    }
}
