package com.rankedfinance.plan;

import static com.rankedfinance.plan.IncomeSourceBuilder.source;
import static org.assertj.core.api.Assertions.assertThat;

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
import com.rankedfinance.ranks.ProjectionOutcome;
import com.rankedfinance.ranks.Rank;
import com.rankedfinance.ranks.RankRepository;
import com.rankedfinance.ranks.RankService;
import com.rankedfinance.user.UserRepository;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.HashSet;
import java.util.List;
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

// Against real Postgres: the plan reads accounts, goals, rank facts, and monthly totals together.
@SpringBootTest
@Import({TestcontainersConfiguration.class, FixedClock.class})
class PlanServiceTest {

    @Autowired PlanService service;
    @Autowired RankService rankService;
    @Autowired PlanRepository plan;
    @Autowired IncomeSourceRepository incomeSources;
    @Autowired JdbcClient jdbc;
    @Autowired UserRepository users;
    @Autowired AccountRepository accounts;
    @Autowired CategoryRepository categories;
    @Autowired MonthlyTotalsRepository monthlyTotals;
    @Autowired RankRepository ranks;
    @Autowired Clock clock;

    UUID ownerId;
    UUID household;
    UUID checking;

    @BeforeEach
    void setUp() {
        ownerId = TestOwner.create(jdbc);
        household = TestOwner.householdOf(jdbc, ownerId);
        TestHousehold.enter(household);
    }

    @AfterEach
    void cleanUp() {
        TestDatabase.deleteAllRows(jdbc);
    }

    private LocalDate today() {
        return LocalDate.now(clock.withZone(TestOwner.timeZone(jdbc, ownerId)));
    }

    /**
     * Held Silver: a 1,500.00 emergency fund, no debt, and three months of 3,000.00 pay and
     * 2,000.00 spending. Gold asks for 6,000.00 (three months of spending), and 1,000.00 a month is
     * free for the plan.
     */
    private void silverPerson(int monthsOfHistory) {
        checking = account("Checking", AccountKind.CASH, "500.00");
        UUID fund = account("Fund", AccountKind.CASH, "1500.00");
        jdbc.sql("update accounts set emergency_fund = true where id = :id")
                .param("id", fund)
                .update();
        YearMonth thisMonth = YearMonth.from(today());
        Set<YearMonth> months = new HashSet<>();
        for (int i = 1; i <= monthsOfHistory; i++) {
            YearMonth month = thisMonth.minusMonths(i);
            add(checking, month.atDay(1), "3000.00", "income.paycheck");
            add(checking, month.atDay(2), "-2000.00", "food.groceries");
            months.add(month);
        }
        monthlyTotals.recompute(TestOwner.householdOf(jdbc, ownerId), months);
        ranks.saveState(household, Optional.of(Rank.SILVER), today().minusDays(30));
    }

    private UUID account(String name, AccountKind kind, String balance) {
        UUID id =
                accounts.insertManual(
                        TestOwner.householdOf(jdbc, ownerId),
                        ownerId,
                        new NewManualAccount(
                                name, null, null, kind, "USD", null, null, UpdateReminder.MONTHLY));
        accounts.upsertSnapshot(
                TestOwner.householdOf(jdbc, ownerId), id, today(), new BigDecimal(balance));
        return id;
    }

    private void add(UUID accountId, LocalDate date, String amount, String category) {
        UUID id = UUID.randomUUID();
        jdbc.sql(
                        """
                        insert into transactions (id, household_id, account_id, provider_transaction_id,
                          date, amount, currency, pending, description, category_id)
                        values (:id, (select household_id from accounts where id = :a), :a, :p, :date, :amount, 'USD', false, 'x', :c)
                        """)
                .param("id", id)
                .param("a", accountId)
                .param("p", id.toString())
                .param("date", date)
                .param("amount", new BigDecimal(amount))
                .param("c", categories.findByKey(category).orElseThrow().id())
                .update();
    }

    private static List<PlanStepView> routeSteps(PlanResponse response) {
        return response.route().stream().flatMap(s -> s.steps().stream()).toList();
    }

    private static PlanStepView step(PlanResponse response, String id) {
        return routeSteps(response).stream()
                .filter(s -> s.id().equals(id))
                .findFirst()
                .orElseThrow();
    }

    @Test
    void aSilverPersonsPlanStartsAtGold() {
        silverPerson(3);

        PlanResponse response = service.plan(household);

        assertThat(response.currency()).isEqualTo("USD");
        assertThat(response.payoffOrder()).isEqualTo("highest_apr");
        assertThat(response.freePerMonth()).isEqualTo("1000.00");
        assertThat(response.income()).isEqualTo("3000.00");
        assertThat(response.expenses()).isEqualTo("2000.00");
        assertThat(response.months()).isEqualTo(3);
        assertThat(response.reached()).containsExactly("iron", "bronze", "silver");
        assertThat(response.reachedSteps()).allMatch(s -> s.status().equals("done"));

        PlanSectionView first = response.route().getFirst();
        assertThat(first.kind()).isEqualTo("rank");
        assertThat(first.rank()).isEqualTo("gold");
        PlanStepView gold = first.steps().getFirst();
        assertThat(gold.id()).isEqualTo("gold:save_emergency_fund");
        assertThat(gold.kind()).isEqualTo("rank");
        assertThat(gold.number()).isEqualTo(1);
        assertThat(gold.status()).isEqualTo("now");
        assertThat(gold.current()).isEqualTo("1500.00");
        assertThat(gold.target()).isEqualTo("6000.00");
        assertThat(gold.percent()).isEqualTo(25);
        // 4,500.00 to go at 1,000.00 a month: done in the fifth month.
        assertThat(gold.projection()).isEqualTo("projected");
        assertThat(gold.projectedOn()).isEqualTo(today().plusMonths(5));
        assertThat(gold.reachable()).isTrue();

        assertThat(routeSteps(response)).noneMatch(s -> s.action().equals("invest_share"));
    }

    @Test
    void goalBalanceComesFromItsAccount() {
        silverPerson(3);
        UUID savings = account("Savings", AccountKind.CASH, "800.00");
        UUID goal =
                plan.insertGoal(
                        household, "Trip", new BigDecimal("2000.00"), null, savings, Rank.SILVER);

        PlanStepView view = step(service.plan(household), goal.toString());

        assertThat(view.kind()).isEqualTo("goal");
        assertThat(view.name()).isEqualTo("Trip");
        assertThat(view.accountId()).isEqualTo(savings);
        assertThat(view.accountName()).isEqualTo("Savings");
        assertThat(view.current()).isEqualTo("800.00");
        assertThat(view.target()).isEqualTo("2000.00");
        assertThat(view.percent()).isEqualTo(40);
        assertThat(view.status()).isEqualTo("now");
    }

    // Goals in reached ranks' gaps merge into the first gap; each says which gap it's stored in, so
    // the page can move it there.
    @Test
    void goalsSayWhichGapTheyAreStoredIn() {
        silverPerson(3);
        UUID before =
                plan.insertGoal(household, "Bike", new BigDecimal("500.00"), null, null, null);
        UUID afterSilver =
                plan.insertGoal(
                        household, "Trip", new BigDecimal("900.00"), null, null, Rank.SILVER);

        PlanResponse response = service.plan(household);

        assertThat(step(response, before.toString()).goalAfterRank()).isNull();
        assertThat(step(response, afterSilver.toString()).goalAfterRank()).isEqualTo("silver");
        assertThat(
                        response.route().stream()
                                .flatMap(s -> s.steps().stream())
                                .filter(s -> s.kind().equals("rank"))
                                .map(PlanStepView::goalAfterRank))
                .containsOnlyNulls();
    }

    @Test
    void aClosedLinkedAccountCountsZero() {
        silverPerson(3);
        UUID savings = account("Savings", AccountKind.CASH, "800.00");
        UUID goal =
                plan.insertGoal(
                        household, "Trip", new BigDecimal("2000.00"), null, savings, Rank.SILVER);
        UUID unlinked =
                plan.insertGoal(
                        household, "Bike", new BigDecimal("500.00"), null, null, Rank.SILVER);
        accounts.setClosedOn(TestOwner.householdOf(jdbc, ownerId), savings, today().minusDays(3));

        PlanResponse response = service.plan(household);

        PlanStepView closed = step(response, goal.toString());
        assertThat(closed.current()).isEqualTo("0.00");
        assertThat(closed.percent()).isZero();
        assertThat(closed.status()).isEqualTo("now");
        // 2,000.00 at 1,000.00 a month, from nothing.
        assertThat(closed.projectedOn()).isEqualTo(today().plusMonths(2));
        PlanStepView bike = step(response, unlinked.toString());
        assertThat(bike.current()).isNull();
        assertThat(bike.percent()).isNull();
        assertThat(bike.status()).isEqualTo("not_started");
    }

    // Net worth and ranks leave an account in another currency out until rates arrive (M8), and
    // never count it 1:1: neither does a goal.
    @Test
    void aGoalInTheOtherCurrencyCountsZero() {
        silverPerson(3);
        UUID cad =
                accounts.insertManual(
                        TestOwner.householdOf(jdbc, ownerId),
                        ownerId,
                        new NewManualAccount(
                                "Loonies",
                                null,
                                null,
                                AccountKind.CASH,
                                "CAD",
                                null,
                                null,
                                UpdateReminder.MONTHLY));
        accounts.upsertSnapshot(
                TestOwner.householdOf(jdbc, ownerId), cad, today(), new BigDecimal("800.00"));
        UUID goal =
                plan.insertGoal(
                        household, "Trip", new BigDecimal("2000.00"), null, cad, Rank.SILVER);

        PlanStepView view = step(service.plan(household), goal.toString());

        assertThat(view.current()).isEqualTo("0.00");
        assertThat(view.percent()).isZero();
        assertThat(view.projectedOn()).isEqualTo(today().plusMonths(2));
    }

    @Test
    void unreachableGoalIsFlagged() {
        silverPerson(3);
        UUID soon =
                plan.insertGoal(
                        household,
                        "Car",
                        new BigDecimal("50000.00"),
                        today().plusMonths(3),
                        null,
                        Rank.GOLD);
        UUID later =
                plan.insertGoal(
                        household,
                        "Couch",
                        new BigDecimal("100.00"),
                        today().plusYears(30),
                        null,
                        Rank.GOLD);

        PlanResponse response = service.plan(household);

        PlanStepView car = step(response, soon.toString());
        assertThat(car.targetDate()).isEqualTo(today().plusMonths(3));
        assertThat(car.projectedOn()).isAfter(car.targetDate());
        assertThat(car.reachable()).isFalse();
        assertThat(step(response, later.toString()).reachable()).isTrue();
    }

    @Test
    void planDatesAssumeSevenPercentGrowth() {
        // Legend is 25 x 24,000.00 = 600,000.00. Worked by hand, apart from the code:
        // - The emergency fund goes from 1,500.00 to 6,000.00 at 1,000.00 a month, so it fills in
        //   5 months (4.5 rounded up).
        // - After that, 1,000.00 a month plus the 100,000.00 invested compound monthly at
        //   1.07^(1/12) - 1, and about 6,500.00 of cash (checking plus the full fund) counts toward
        //   the target without growing.
        // - The target is first met at month 185. At 5% it would be month 222, and at 9%, month
        // 159.
        silverPerson(3);
        account("Brokerage", AccountKind.INVESTMENT, "100000.00");

        LocalDate legend = step(service.plan(household), "legend:reach_livable").projectedOn();

        assertThat(legend).isEqualTo(today().plusMonths(185));
        // The Ranks page reads the same plan dates.
        assertThat(
                        rankService.ranks(household).ladder().stream()
                                .filter(r -> r.key().equals("legend"))
                                .findFirst()
                                .orElseThrow()
                                .projectedOn())
                .isEqualTo(legend);
    }

    @Test
    void stepNumbersRunAlongTheRoute() {
        silverPerson(3);
        UUID goal =
                plan.insertGoal(
                        household, "Trip", new BigDecimal("300.00"), null, null, Rank.SILVER);

        List<PlanStepView> steps = routeSteps(service.plan(household));

        assertThat(steps.get(0).id()).isEqualTo(goal.toString());
        assertThat(steps.get(0).number()).isEqualTo(1);
        assertThat(steps.get(0).status()).isEqualTo("not_started");
        assertThat(steps.get(1).id()).isEqualTo("gold:save_emergency_fund");
        assertThat(steps.get(1).number()).isEqualTo(2);
        assertThat(steps.get(1).status()).isEqualTo("next");
        assertThat(steps.get(2).id()).isEqualTo("diamond:reach_livable");
        assertThat(steps.get(2).number()).isEqualTo(3);
        assertThat(steps.get(2).status()).isEqualTo("later");
        for (int i = 0; i < steps.size(); i++) {
            assertThat(steps.get(i).number()).isEqualTo(i + 1);
        }
    }

    @Test
    void datesAreEmptyWithoutTwoMonthsOfHistory() {
        silverPerson(1);

        assertThat(service.dates(household, rankService.today(household))).isEmpty();
        PlanResponse response = service.plan(household);
        assertThat(response.freePerMonth()).isNull();
        assertThat(response.months()).isNull();
        assertThat(step(response, "gold:save_emergency_fund").projection()).isEqualTo("unknown");
    }

    // The cover is saved on top of Gold's fund, so Gold alone never brings the ranks above
    // Platinum.
    @Test
    void aMetRankWaitsForPlatinumEvenWhenTheLoanIsCovered() {
        silverPerson(3);
        account("Brokerage", AccountKind.INVESTMENT, "50000.00");
        UUID loan = account("Car loan", AccountKind.DEBT, "6000.00");
        jdbc.sql("update accounts set debt_type = 'auto', apr = 4.9 where id = :id")
                .param("id", loan)
                .update();
        plan.setRoute(household, loan, LoanRoute.BUILD_COVER);

        var dates = service.dates(household, rankService.today(household)).orElseThrow();

        assertThat(dates.get(Rank.DIAMOND).unlocksWith()).isEqualTo(Rank.PLATINUM);
        assertThat(dates.get(Rank.PLATINUM).projectedOn())
                .isAfter(dates.get(Rank.GOLD).projectedOn());
    }

    // --- steady pay ---

    private void paid(IncomeSourceBuilder source) {
        incomeSources.insert(household, source.details());
    }

    @Test
    void withoutIncomeSourcesThePlanAveragesWhatCameIn() {
        silverPerson(3);
        paid(source().inactive());

        PlanResponse response = service.plan(household);

        assertThat(response.incomeMode()).isEqualTo("history");
        assertThat(response.income()).isEqualTo("3000.00");
        assertThat(response.incomeSummary()).isEmpty();
        assertThat(response.extraPay()).isNull();
        assertThat(response.workMore()).isNull();
    }

    @Test
    void anIncomeSourceSetsTheIncomeThePlanCountsOn() {
        silverPerson(3);
        // 2 x 1,250.00 a month, under the 3,000.00 that came in.
        incomeSources.insert(
                household,
                new IncomeSource.Details(
                        "Day job",
                        IncomeType.SALARY,
                        PaySchedule.BIWEEKLY,
                        new BigDecimal("1250.00"),
                        null,
                        null,
                        null,
                        checking,
                        ownerId,
                        null,
                        true));

        PlanResponse response = service.plan(household);

        assertThat(response.incomeMode()).isEqualTo("steady");
        assertThat(response.income()).isEqualTo("2500.00");
        assertThat(response.expenses()).isEqualTo("2000.00");
        assertThat(response.freePerMonth()).isEqualTo("500.00");
        assertThat(response.months()).isEqualTo(3);
        // 4,500.00 to go at 500.00 a month.
        LocalDate gold = step(response, "gold:save_emergency_fund").projectedOn();
        assertThat(gold).isEqualTo(today().plusMonths(9));
        // The Ranks page reads the same date.
        var today = rankService.today(household);
        assertThat(service.dates(household, today).orElseThrow().get(Rank.GOLD).projectedOn())
                .isEqualTo(gold);
        assertThat(response.incomeSummary())
                .singleElement()
                .satisfies(
                        s -> {
                            assertThat(s.name()).isEqualTo("Day job");
                            assertThat(s.type()).isEqualTo("salary");
                            assertThat(s.schedule()).isEqualTo("biweekly");
                            assertThat(s.monthlyAmount()).isEqualTo("2500.00");
                            assertThat(s.earnerName()).isEqualTo("Owner");
                            assertThat(s.estimatedShiftPay()).isNull();
                        });
        // A salary with no shift amount has no shifts to pick up.
        assertThat(response.workMore()).isNull();
    }

    // The held rank reads real numbers only (docs/design.md, "Life events").
    @Test
    void anIncomeSourceNeverChangesARank() {
        silverPerson(3);
        var before = rankService.today(household);

        paid(source().pays(IncomeType.SALARY, PaySchedule.MONTHLY, "90000.00"));

        var after = rankService.today(household);
        assertThat(after.held()).isEqualTo(before.held());
        assertThat(after.result()).isEqualTo(before.result());
    }

    @Test
    void lastMonthsExtraPayBringsTheStepCloser() {
        silverPerson(3);
        paid(source().pays(IncomeType.SALARY, PaySchedule.MONTHLY, "2500.00"));
        // This month hasn't passed 2,500.00 yet, so October's 3,000.00 is compared.
        add(checking, today().withDayOfMonth(2), "2500.00", "income.paycheck");

        ExtraPayView extra = service.plan(household).extraPay();

        assertThat(extra.period()).isEqualTo("last_month");
        assertThat(extra.steadyMonthly()).isEqualTo("2500.00");
        assertThat(extra.earnedIncome()).isEqualTo("3000.00");
        assertThat(extra.extraAmount()).isEqualTo("500.00");
        assertThat(extra.stepId()).isEqualTo("gold:save_emergency_fund");
        // 500.00 is one month of the plan: Aug 27 back to Jul 27, 2027.
        assertThat(extra.stepDaysCloser()).isEqualTo(31);
        assertThat(extra.rank()).isEqualTo("gold");
        assertThat(extra.rankDaysCloser()).isEqualTo(31);
    }

    @Test
    void thisMonthsExtraPayCountsAsSoonAsItPassesSteadyPay() {
        silverPerson(3);
        paid(source().pays(IncomeType.SALARY, PaySchedule.MONTHLY, "2500.00"));
        add(checking, today().withDayOfMonth(2), "2500.00", "income.paycheck");
        add(checking, today(), "250.00", "income.paycheck");
        add(checking, today(), "900.00", "income.tax_refund");
        // Last month's last day and tomorrow aren't this month so far.
        add(checking, today().withDayOfMonth(1).minusDays(1), "70.00", "income.paycheck");
        add(checking, today().plusDays(1), "70.00", "income.paycheck");

        ExtraPayView extra = service.plan(household).extraPay();

        assertThat(extra.period()).isEqualTo("current_month");
        assertThat(extra.earnedIncome()).isEqualTo("2750.00");
        assertThat(extra.extraAmount()).isEqualTo("250.00");
    }

    @Test
    void extraShiftsShowTheirDates() {
        silverPerson(3);
        // 4 x 625.00 = 2,500.00 a month; a shift is a fifth of a week, 125.00.
        paid(source().name("Bar").pays(IncomeType.TIPS, PaySchedule.WEEKLY, "625.00"));

        PlanResponse response = service.plan(household);

        assertThat(response.incomeSummary().getFirst().estimatedShiftPay()).isEqualTo("125.00");
        WorkMoreView work = response.workMore();
        assertThat(work.sourceName()).isEqualTo("Bar");
        assertThat(work.sourceType()).isEqualTo("tips");
        assertThat(work.shiftPay()).isEqualTo("125.00");
        assertThat(work.estimated()).isTrue();
        assertThat(work.stepId()).isEqualTo("gold:save_emergency_fund");
        assertThat(work.rank()).isEqualTo("gold");
        assertThat(work.baselineRank().projection()).isEqualTo("projected");
        assertThat(work.baselineRank().projectedOn()).isEqualTo(today().plusMonths(9));
        assertThat(work.baselineRank().daysSooner()).isNull();
        // 4,500.00 at 1,000.00, 1,500.00, and 2,000.00 a month.
        assertThat(work.scenarios())
                .extracting(WorkMoreScenarioView::extraShifts)
                .containsExactly(1, 2, 3);
        assertThat(work.scenarios())
                .extracting(WorkMoreScenarioView::addedMonthly)
                .containsExactly("500.00", "1000.00", "1500.00");
        assertThat(work.scenarios())
                .extracting(s -> s.rank().projectedOn())
                .containsExactly(
                        today().plusMonths(5), today().plusMonths(3), today().plusMonths(3));
        assertThat(work.scenarios())
                .extracting(s -> s.step().monthsSooner())
                .containsExactly(4, 6, 6);
    }

    @Test
    void steadyPayStillNeedsTwoMonthsOfSpending() {
        silverPerson(1);
        paid(source().pays(IncomeType.TIPS, PaySchedule.MONTHLY, "2500.00"));

        PlanResponse response = service.plan(household);

        assertThat(service.dates(household, rankService.today(household))).isEmpty();
        assertThat(response.incomeMode()).isEqualTo("steady");
        assertThat(response.income()).isNull();
        assertThat(response.incomeSummary()).hasSize(1);
        assertThat(response.workMore()).isNull();
        // The extra is known; what it would save isn't.
        assertThat(response.extraPay().extraAmount()).isEqualTo("500.00");
        assertThat(response.extraPay().stepDaysCloser()).isNull();
    }

    // --- spending more than comes in ---

    /**
     * The Silver person with 1,200.00 more spent in each of the last two months: 3,200.00 against
     * 3,000.00. Over the three months 200.00 a month is still left on average.
     */
    private void overspendingPerson() {
        silverPerson(3);
        YearMonth thisMonth = YearMonth.from(today());
        Set<YearMonth> months = new HashSet<>();
        for (int i = 1; i <= 2; i++) {
            add(checking, thisMonth.minusMonths(i).atDay(3), "-1200.00", "food.restaurants");
            months.add(thisMonth.minusMonths(i));
        }
        monthlyTotals.recompute(household, months);
    }

    @Test
    void spendingMoreThanComesInIsTheFirstStep() {
        overspendingPerson();

        PlanResponse response = service.plan(household);

        assertThat(response.cashFlowBlocked()).isTrue();
        // Nothing is free until it's fixed, while the averages stay the real ones.
        assertThat(response.freePerMonth()).isEqualTo("0.00");
        assertThat(response.income()).isEqualTo("3000.00");
        assertThat(response.expenses()).isEqualTo("2800.00");
        PlanSectionView first = response.route().getFirst();
        assertThat(first.kind()).isEqualTo("cash_flow");
        assertThat(first.rank()).isNull();
        assertThat(first.afterRank()).isNull();
        assertThat(first.recovery()).isFalse();
        PlanStepView step = first.steps().getFirst();
        assertThat(step.id()).isEqualTo("cash_flow:spend_less_than_income");
        assertThat(step.kind()).isEqualTo("cash_flow");
        assertThat(step.action()).isEqualTo("spend_less_than_income");
        assertThat(step.number()).isEqualTo(1);
        assertThat(step.status()).isEqualTo("now");
        assertThat(step.projection()).isEqualTo("unknown");
        assertThat(step.reachable()).isTrue();
        assertThat(step.percent()).isNull();
        assertThat(step.options()).isNull();
        assertThat(step.spendingGuard())
                .isEqualTo(
                        new SpendingGuardView(
                                "200.00",
                                "3000.00",
                                "3200.00",
                                List.of("2026-09", "2026-10"),
                                List.of(
                                        new CategoryAmountView(
                                                "food.groceries", "Groceries", "2000.00", 63),
                                        new CategoryAmountView(
                                                "food.restaurants",
                                                "Restaurants",
                                                "1200.00",
                                                38))));
    }

    @Test
    void everyOtherStepWaitsInsteadOfBeingLate() {
        overspendingPerson();
        plan.insertGoal(
                household,
                "Car",
                new BigDecimal("50000.00"),
                today().plusMonths(3),
                null,
                Rank.GOLD);
        // Low-rate and not covered, so Platinum has a step for it.
        UUID loan = account("Car loan", AccountKind.DEBT, "6000.00");
        jdbc.sql("update accounts set debt_type = 'auto', apr = 4.9 where id = :id")
                .param("id", loan)
                .update();

        List<PlanStepView> steps = routeSteps(service.plan(household));

        assertThat(steps).hasSizeGreaterThan(3);
        assertThat(steps.stream().skip(1))
                .allSatisfy(
                        s -> {
                            assertThat(s.status()).isEqualTo("waiting");
                            assertThat(s.projection()).isEqualTo("waiting");
                            assertThat(s.projectedOn()).isNull();
                            assertThat(s.reachable()).isTrue();
                            assertThat(s.options()).isNull();
                            assertThat(s.spendingGuard()).isNull();
                        });
        assertThat(steps).extracting(PlanStepView::kind).contains("goal", "rank");
        for (int i = 0; i < steps.size(); i++) {
            assertThat(steps.get(i).number()).isEqualTo(i + 1);
        }
    }

    @Test
    void aDoneStepStaysDoneWhileTheRestWait() {
        overspendingPerson();
        UUID savings = account("Savings", AccountKind.CASH, "800.00");
        UUID saved =
                plan.insertGoal(
                        household, "Bike", new BigDecimal("500.00"), null, savings, Rank.SILVER);

        PlanStepView bike = step(service.plan(household), saved.toString());

        assertThat(bike.status()).isEqualTo("done");
        assertThat(bike.number()).isZero();
        assertThat(bike.projection()).isEqualTo("reached");
    }

    @Test
    void steadyPayDoesntHideSpendingMoreThanCameIn() {
        overspendingPerson();
        paid(source().name("Bar").pays(IncomeType.TIPS, PaySchedule.WEEKLY, "700.00"));

        PlanResponse response = service.plan(household);

        assertThat(response.cashFlowBlocked()).isTrue();
        assertThat(response.income()).isEqualTo("2800.00");
        assertThat(response.freePerMonth()).isEqualTo("0.00");
        // Never lead with "make more money".
        assertThat(response.workMore()).isNull();
        // October's 3,000.00 is still extra; there is no date for it to move.
        assertThat(response.extraPay().extraAmount()).isEqualTo("200.00");
        assertThat(response.extraPay().stepId()).isEqualTo("cash_flow:spend_less_than_income");
        assertThat(response.extraPay().stepDaysCloser()).isNull();
        assertThat(response.extraPay().rankDaysCloser()).isNull();
    }

    @Test
    void theRanksPageHasNoPaceWhileSpendingMoreThanComesIn() {
        overspendingPerson();

        var ladder = rankService.ranks(household).ladder();

        assertThat(ladder.stream().filter(r -> r.key().equals("silver")).findFirst().get())
                .extracting(r -> r.projection())
                .isEqualTo("reached");
        assertThat(ladder.stream().filter(r -> List.of("gold", "legend").contains(r.key())))
                .hasSize(2)
                .allSatisfy(
                        r -> {
                            assertThat(r.projection()).isEqualTo("no_pace");
                            assertThat(r.projectedOn()).isNull();
                        });
    }

    // --- options for a goal that misses its date ---

    @Test
    void aGoalThatMissesItsDateHasOptions() {
        silverPerson(3);
        paid(source().name("Bar").pays(IncomeType.TIPS, PaySchedule.WEEKLY, "750.00"));
        LocalDate date = today().plusMonths(3);
        UUID trip =
                plan.insertGoal(
                        household, "Trip", new BigDecimal("6000.00"), date, null, Rank.SILVER);
        UUID bike =
                plan.insertGoal(
                        household, "Bike", new BigDecimal("500.00"), null, null, Rank.SILVER);

        PlanResponse response = service.plan(household);

        assertThat(response.cashFlowBlocked()).isFalse();
        PlanStepView view = step(response, trip.toString());
        assertThat(view.reachable()).isFalse();
        // 1,000.00 a month; a shift is 150.00, so two more a week make it 2,200.00.
        assertThat(view.options())
                .isEqualTo(
                        new GoalOptionsView(
                                new LaterDateOptionView(today().plusMonths(6), "6000.00", 3),
                                new SmallerGoalOptionView("3000.00", date),
                                new SpendLessOptionView(
                                        "1000.00",
                                        date,
                                        List.of(
                                                new CategorySpendView(
                                                        "food.groceries", "Groceries", "2000.00"))),
                                new ExtraShiftsOptionView(
                                        2, "Bar", "tips", "150.00", true, "1200.00", date)));
        assertThat(step(response, bike.toString()).options()).isNull();
        assertThat(step(response, "gold:save_emergency_fund").options()).isNull();
        assertThat(step(response, "gold:save_emergency_fund").spendingGuard()).isNull();
    }

    // --- life events ---

    private UUID event(String name, String amount, LocalDate date, String change, Rank afterRank) {
        return plan.insertGoal(
                household,
                new PlanGoal.Details(
                        name,
                        new BigDecimal(amount),
                        date,
                        null,
                        LifeEventPreset.CUSTOM,
                        new BigDecimal(change),
                        null),
                afterRank);
    }

    @Test
    void anUpcomingCostMovesTheDatesAndGivesGoldASecondTarget() {
        silverPerson(3);
        LocalDate moving = today().plusMonths(2);
        UUID move = event("Move out", "1000.00", moving, "400.00", Rank.LEGEND);

        PlanResponse response = service.plan(household);

        // 1,500.00 and two months of 1,000.00, then 600.00 a month to 3 x 2,400.00: month 9.
        PlanStepView gold = step(response, "gold:save_emergency_fund");
        assertThat(gold.projectedOn()).isEqualTo(today().plusMonths(9));
        assertThat(gold.target()).isEqualTo("6000.00");
        assertThat(gold.percent()).isEqualTo(25);
        assertThat(gold.afterEvent())
                .isEqualTo(new AfterEventTargetView("7200.00", "Move out", moving, 1));
        assertThat(gold.costChangeState()).isNull();
        assertThat(gold.monthlyCostChange()).isNull();
        PlanStepView view = step(response, move.toString());
        assertThat(view.eventPreset()).isEqualTo("custom");
        assertThat(view.monthlyCostChange()).isEqualTo("400.00");
        assertThat(view.costChangeState()).isEqualTo("upcoming");
        assertThat(view.costChangeRetiredOn()).isNull();
        // The clock says November 27, so the move is on January 27.
        assertThat(view.costChangeAutoRetiresOn()).isEqualTo(LocalDate.of(2027, 4, 1));
        assertThat(view.afterEvent()).isNull();
        // What is free now is still what is free now.
        assertThat(response.freePerMonth()).isEqualTo("1000.00");
        assertThat(
                        service.dates(household, rankService.today(household))
                                .orElseThrow()
                                .get(Rank.GOLD)
                                .projectedOn())
                .isEqualTo(gold.projectedOn());
    }

    @Test
    void anEventWithNothingToSaveTakesNoStepNumber() {
        silverPerson(3);
        UUID daycare = event("Daycare", "0.00", today().plusMonths(1), "-500.00", Rank.SILVER);

        PlanResponse response = service.plan(household);

        PlanStepView view = step(response, daycare.toString());
        assertThat(view.number()).isZero();
        assertThat(view.status()).isEqualTo("later");
        assertThat(view.projection()).isEqualTo("unknown");
        assertThat(view.projectedOn()).isNull();
        assertThat(view.reachable()).isTrue();
        assertThat(view.current()).isNull();
        assertThat(view.target()).isEqualTo("0.00");
        assertThat(view.percent()).isNull();
        assertThat(view.options()).isNull();
        assertThat(view.monthlyCostChange()).isEqualTo("-500.00");
        PlanStepView gold = step(response, "gold:save_emergency_fund");
        assertThat(gold.number()).isEqualTo(1);
        assertThat(gold.status()).isEqualTo("now");
        assertThat(gold.afterEvent().target()).isEqualTo("4500.00");
        // 2,500.00, then 1,500.00 a month to 4,500.00.
        assertThat(gold.projectedOn()).isEqualTo(today().plusMonths(3));
    }

    @Test
    void aRetiredEventIsDoneAndCountsNoMore() {
        silverPerson(3);
        LocalDate gold = step(service.plan(household), "gold:save_emergency_fund").projectedOn();
        UUID old = event("Rent", "0.00", LocalDate.of(2026, 8, 31), "900.00", Rank.SILVER);

        PlanResponse response = service.plan(household);

        PlanStepView view = step(response, old.toString());
        assertThat(view.number()).isZero();
        assertThat(view.status()).isEqualTo("done");
        assertThat(view.projection()).isEqualTo("reached");
        assertThat(view.costChangeState()).isEqualTo("retired");
        assertThat(view.costChangeRetiredOn()).isNull();
        assertThat(view.costChangeAutoRetiresOn()).isEqualTo(LocalDate.of(2026, 11, 1));
        assertThat(step(response, "gold:save_emergency_fund").projectedOn()).isEqualTo(gold);
        assertThat(step(response, "gold:save_emergency_fund").afterEvent()).isNull();
    }

    @Test
    void anEventWithNothingToSaveDoesntWaitForSpendingLess() {
        overspendingPerson();
        UUID daycare = event("Daycare", "0.00", today().plusMonths(1), "-500.00", null);

        List<PlanStepView> steps = routeSteps(service.plan(household));

        assertThat(steps.get(0).status()).isEqualTo("now");
        PlanStepView view = steps.get(1);
        assertThat(view.id()).isEqualTo(daycare.toString());
        assertThat(view.number()).isZero();
        assertThat(view.status()).isEqualTo("later");
        assertThat(view.projection()).isEqualTo("unknown");
        assertThat(steps.get(2).number()).isEqualTo(2);
        assertThat(steps.get(2).status()).isEqualTo("waiting");
    }

    // The held rank reads real numbers only (docs/design.md, "Life events").
    @Test
    void anEventNeverChangesARankAndGoldStaysReached() {
        silverPerson(3);
        UUID more = account("More", AccountKind.CASH, "5000.00");
        jdbc.sql("update accounts set emergency_fund = true where id = :id")
                .param("id", more)
                .update();
        ranks.saveState(household, Optional.of(Rank.GOLD), today().minusDays(30));
        var before = rankService.today(household);

        event("Rent", "0.00", today(), "1000.00", null);

        var after = rankService.today(household);
        assertThat(after.held()).contains(Rank.GOLD).isEqualTo(before.held());
        assertThat(after.result()).isEqualTo(before.result());
        assertThat(after.facts()).isEqualTo(before.facts());
        // 6,500.00 is saved: enough today, and not for 3 x 3,000.00.
        PlanResponse response = service.plan(household);
        assertThat(response.reached()).contains("gold");
        PlanStepView gold =
                response.reachedSteps().stream()
                        .filter(s -> s.id().equals("gold:save_emergency_fund"))
                        .findFirst()
                        .orElseThrow();
        assertThat(gold.status()).isEqualTo("done");
        assertThat(gold.projection()).isEqualTo("reached");
        assertThat(gold.afterEvent())
                .isEqualTo(new AfterEventTargetView("9000.00", "Rent", today(), 1));
        assertThat(service.dates(household, after).orElseThrow().get(Rank.GOLD).outcome())
                .isEqualTo(ProjectionOutcome.REACHED);
    }

    @Test
    void theYearsOfSpendingComeFromTheRules() {
        silverPerson(3);
        LocalDate before = step(service.plan(household), "legend:reach_livable").projectedOn();
        event("Gym", "0.00", today(), "-100.00", null);
        event("Rent", "0.00", today(), "100.00", null);

        // The two cancel out: nothing moves, and Gold has no second target.
        PlanResponse even = service.plan(household);
        assertThat(step(even, "legend:reach_livable").projectedOn()).isEqualTo(before);
        assertThat(step(even, "gold:save_emergency_fund").afterEvent()).isNull();

        // 1,000.00 less a month makes Gold 3,000.00 and Legend's 25 years 300,000.00. Worked apart
        // from the code: 2,000.00 a month fills the fund in month 1, the rest compounds at
        // 1.07^(1/12) - 1, and with 3,500.00 of cash the target is first met at month 109.
        event("Loan ends", "0.00", today(), "-1000.00", null);
        assertThat(step(service.plan(household), "legend:reach_livable").projectedOn())
                .isEqualTo(today().plusMonths(109));
    }
}
