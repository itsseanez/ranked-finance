package com.rankedfinance.plan;

import static com.rankedfinance.accounts.DebtType.AUTO;
import static com.rankedfinance.accounts.DebtType.CARD;
import static com.rankedfinance.accounts.DebtType.MORTGAGE;
import static com.rankedfinance.accounts.DebtType.STUDENT;
import static com.rankedfinance.plan.PlanInputsBuilder.planFor;
import static com.rankedfinance.ranks.RankFactsBuilder.aGoldPerson;
import static com.rankedfinance.ranks.RankFactsBuilder.aPersonWithNothing;
import static com.rankedfinance.ranks.RankFactsBuilder.aPlatinumPerson;
import static com.rankedfinance.ranks.RankFactsBuilder.aSilverPerson;
import static com.rankedfinance.ranks.RankFactsBuilder.anIronPerson;
import static org.assertj.core.api.Assertions.assertThat;

import com.rankedfinance.accounts.AccountKind;
import com.rankedfinance.plan.PlanSection.CashFlowSection;
import com.rankedfinance.plan.PlanSection.GoalGap;
import com.rankedfinance.plan.PlanSection.RankSection;
import com.rankedfinance.ranks.Rank;
import com.rankedfinance.ranks.RankFacts;
import com.rankedfinance.ranks.RankFactsBuilder;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

class PlanStepsTest {

    private static final UUID CAPITAL_ONE = UUID.fromString("00000000-0000-0000-0000-00000000c001");
    private static final UUID DISCOVER = UUID.fromString("00000000-0000-0000-0000-00000000d001");

    @Test
    void nothingReachedStartsWithAddAccount() {
        PlanLayout layout = planFor(aPersonWithNothing()).build();

        assertThat(layout.reached()).isEmpty();
        RankSection iron = rankSection(layout.route().getFirst());
        assertThat(iron.rank()).isEqualTo(Rank.IRON);
        assertThat(iron.steps()).extracting(PlanStep::id).containsExactly("iron:add_account");
        assertThat(iron.steps().getFirst().done()).isFalse();
    }

    @Test
    void noEmergencyFundAsksToChooseOne() {
        PlanLayout layout = planFor(anIronPerson()).build();

        assertThat(layout.reached()).containsExactly(Rank.IRON);
        RankSection bronze = rankSection(layout.route().getFirst());
        assertThat(bronze.rank()).isEqualTo(Rank.BRONZE);
        assertThat(bronze.steps())
                .extracting(PlanStep::id)
                .containsExactly("bronze:choose_emergency_fund");
    }

    @Test
    void twoCardsMakeTwoSilverStepsHighestAprFirst() {
        PlanLayout layout = planFor(twoCards()).build();

        assertThat(layout.reached()).containsExactly(Rank.IRON, Rank.BRONZE);
        RankSection silver = section(layout, Rank.SILVER);
        assertThat(silver.steps()).hasSize(2);
        PlanStep first = silver.steps().get(0);
        PlanStep second = silver.steps().get(1);
        assertThat(first.id()).isEqualTo("silver:pay_off_debt:" + CAPITAL_ONE);
        assertThat(first.action()).isEqualTo("pay_off_debt");
        assertThat(first.accountId()).isEqualTo(CAPITAL_ONE);
        assertThat(first.current()).isEqualByComparingTo("1520.00");
        assertThat(first.target()).isEqualByComparingTo("0");
        assertThat(first.apr()).isEqualByComparingTo("29.99");
        assertThat(first.partIndex()).isEqualTo(1);
        assertThat(first.partCount()).isEqualTo(2);
        assertThat(first.done()).isFalse();
        assertThat(second.accountId()).isEqualTo(DISCOVER);
        assertThat(second.partIndex()).isEqualTo(2);
        assertThat(second.partCount()).isEqualTo(2);
        // Paying the cards off is Silver's job; Platinum doesn't list them again.
        assertThat(
                        layout.route().stream()
                                .filter(RankSection.class::isInstance)
                                .map(RankSection.class::cast)
                                .flatMap(section -> section.steps().stream())
                                .filter(step -> step.rank() == Rank.PLATINUM))
                .isEmpty();
    }

    @Test
    void smallestBalanceFirstSwapsThem() {
        PlanLayout layout = planFor(twoCards()).order(PayoffOrder.SMALLEST_BALANCE).build();

        assertThat(section(layout, Rank.SILVER).steps())
                .extracting(PlanStep::accountId)
                .containsExactly(DISCOVER, CAPITAL_ONE);
    }

    @Test
    void tiesAndMissingAprsOrderTheSameEveryTime() {
        UUID low = UUID.fromString("00000000-0000-0000-0000-000000000001");
        UUID high = UUID.fromString("00000000-0000-0000-0000-000000000002");
        RankFacts facts =
                anIronPerson()
                        .emergencyFund("1000.00")
                        .debtWithNoApr(CARD, "100.00")
                        .debt(high, CARD, "900.00", "19.990")
                        .debt(low, CARD, "900.00", "19.990")
                        .build();
        UUID noApr = facts.debts().getFirst().id();

        List<PlanLayout> layouts = new ArrayList<>();
        Random random = new Random(42);
        for (int i = 0; i < 3; i++) {
            List<RankFacts.Debt> shuffled = new ArrayList<>(facts.debts());
            Collections.shuffle(shuffled, random);
            RankFacts reordered = withDebts(facts, shuffled);
            for (PayoffOrder order : PayoffOrder.values()) {
                PlanLayout layout = planFor(reordered).order(order).build();
                assertThat(section(layout, Rank.SILVER).steps())
                        .extracting(PlanStep::accountId)
                        .containsExactly(low, high, noApr);
                if (order == PayoffOrder.HIGHEST_APR) {
                    layouts.add(layout);
                }
            }
        }
        assertThat(layouts).allSatisfy(layout -> assertThat(layout).isEqualTo(layouts.getFirst()));
    }

    @Test
    void aDebtWithNoAprIsAnEnterAprStep() {
        RankFacts facts =
                anIronPerson()
                        .emergencyFund("1000.00")
                        .debtWithNoApr(AUTO, "4000.00")
                        .debt(CAPITAL_ONE, CARD, "1520.00", "29.990")
                        .build();
        UUID auto = facts.debts().getFirst().id();

        PlanLayout layout = planFor(facts).build();

        RankSection silver = section(layout, Rank.SILVER);
        assertThat(silver.steps())
                .extracting(PlanStep::action)
                .containsExactly("pay_off_debt", "enter_apr");
        PlanStep enterApr = silver.steps().get(1);
        assertThat(enterApr.id()).isEqualTo("silver:enter_apr:" + auto);
        assertThat(enterApr.apr()).isNull();
        assertThat(enterApr.current()).isEqualByComparingTo("4000.00");
        assertThat(section(layout, Rank.PLATINUM).steps())
                .extracting(PlanStep::accountId)
                .doesNotContain(auto);
    }

    @Test
    void goldStepTargetsThreeMonths() {
        PlanLayout layout = planFor(aSilverPerson().spending("3000.00")).build();

        RankSection gold = section(layout, Rank.GOLD);
        assertThat(gold.steps()).hasSize(1);
        PlanStep step = gold.steps().getFirst();
        assertThat(step.id()).isEqualTo("gold:save_emergency_fund");
        assertThat(step.current()).isEqualByComparingTo("1000.00");
        assertThat(step.target()).isEqualByComparingTo("9000.00");
        assertThat(step.lockedReason()).isNull();
        assertThat(step.done()).isFalse();
    }

    @Test
    void goldWithoutHistoryIsLocked() {
        PlanLayout layout = planFor(aSilverPerson().noSpendingHistory()).build();

        PlanStep step = section(layout, Rank.GOLD).steps().getFirst();
        assertThat(step.action()).isEqualTo("save_emergency_fund");
        assertThat(step.lockedReason()).isEqualTo("needs_spending_history");
        assertThat(step.target()).isNull();
    }

    @Test
    void platinumIsOnlyItsDebtSteps() {
        RankFacts facts =
                aGoldPerson()
                        .debt(STUDENT, "3000.00", "5.500")
                        .debt(AUTO, "8450.00", "6.900")
                        .build();
        UUID student = facts.debts().get(0).id();
        UUID auto = facts.debts().get(1).id();

        PlanLayout layout = planFor(facts).build();

        RankSection platinum = section(layout, Rank.PLATINUM);
        assertThat(platinum.steps())
                .extracting(PlanStep::id)
                .containsExactly(
                        "platinum:pay_off_debt:" + auto, "platinum:pay_off_debt:" + student);
        assertThat(platinum.steps()).extracting(PlanStep::partIndex).containsExactly(1, 2);
        assertThat(platinum.steps()).extracting(PlanStep::partCount).containsOnly(2);
        // 5.5% and 6.9% are at or over the covered rate, so they offer no route.
        assertThat(platinum.steps()).extracting(PlanStep::route).containsOnlyNulls();
    }

    @Test
    void aCoveredLoanIsADoneStep() {
        // Gold needs 9,000.00; the 6,000.00 beyond it covers the 5,000.00 loan.
        RankFacts facts =
                aGoldPerson().emergencyFund("15000.00").debt(STUDENT, "5000.00", "4.000").build();
        UUID loan = facts.debts().getFirst().id();

        PlanLayout layout = planFor(facts).build();

        // Covered is all Platinum asks, so Platinum is reached and the loan shows among its steps.
        assertThat(layout.reached()).contains(Rank.PLATINUM);
        PlanStep covered =
                layout.reachedSteps().stream()
                        .filter(step -> step.rank() == Rank.PLATINUM)
                        .findFirst()
                        .orElseThrow();
        assertThat(covered.action()).isEqualTo("covered");
        assertThat(covered.id()).isEqualTo("platinum:covered:" + loan);
        assertThat(covered.done()).isTrue();
        assertThat(covered.route()).isNull();
        assertThat(covered.current()).isEqualByComparingTo("5000.00");
        assertThat(covered.target()).isEqualByComparingTo("0");
    }

    @Test
    void buildCoverReplacesPayOff() {
        RankFacts facts =
                aGoldPerson().emergencyFund("9000.00").debt(STUDENT, "5000.00", "4.000").build();
        UUID loan = facts.debts().getFirst().id();

        PlanStep noRoute = section(planFor(facts).build(), Rank.PLATINUM).steps().getFirst();
        assertThat(noRoute.id()).isEqualTo("platinum:pay_off_debt:" + loan);
        assertThat(noRoute.route()).isEqualTo("pay_off");

        PlanLayout layout = planFor(facts).route(loan, LoanRoute.BUILD_COVER).build();

        PlanStep cover = section(layout, Rank.PLATINUM).steps().getFirst();
        assertThat(cover.id()).isEqualTo("platinum:build_cover:" + loan);
        assertThat(cover.action()).isEqualTo("build_cover");
        assertThat(cover.route()).isEqualTo("build_cover");
        assertThat(cover.accountId()).isEqualTo(loan);
        assertThat(cover.current()).isEqualByComparingTo("9000.00");
        assertThat(cover.target()).isEqualByComparingTo("14000.00");
        assertThat(cover.done()).isFalse();
    }

    @Test
    void twoBuildCoverLoansTargetCumulatively() {
        // Gold needs 9,000.00; the 5,000.00 beyond it covers one loan but not both, and Platinum
        // covers low-rate loans all or nothing.
        RankFacts facts =
                aGoldPerson()
                        .emergencyFund("14000.00")
                        .debt(AUTO, "3000.00", "3.000")
                        .debt(STUDENT, "5000.00", "4.000")
                        .build();
        UUID auto = facts.debts().get(0).id();
        UUID student = facts.debts().get(1).id();

        PlanLayout layout =
                planFor(facts)
                        .route(auto, LoanRoute.BUILD_COVER)
                        .route(student, LoanRoute.BUILD_COVER)
                        .build();

        List<PlanStep> steps = section(layout, Rank.PLATINUM).steps();
        assertThat(steps.subList(0, 2))
                .extracting(PlanStep::id)
                .containsExactly("platinum:build_cover:" + student, "platinum:build_cover:" + auto);
        assertThat(steps.get(0).target()).isEqualByComparingTo("14000.00");
        assertThat(steps.get(0).done()).isTrue();
        assertThat(steps.get(1).target()).isEqualByComparingTo("17000.00");
        assertThat(steps.get(1).done()).isFalse();
    }

    @Test
    void aMortgageNeverMakesAStep() {
        RankFacts facts = aGoldPerson().debt(MORTGAGE, "300000.00", "6.500").build();
        UUID mortgage = facts.debts().getFirst().id();

        PlanLayout layout = planFor(facts).build();

        assertThat(allSteps(layout)).extracting(PlanStep::accountId).doesNotContain(mortgage);
    }

    @Test
    void diamondToLegendAreOneStepEach() {
        UUID property = UUID.randomUUID();
        PlanLayout layout =
                planFor(
                                aPlatinumPerson()
                                        .spendingWithoutDebtPayments("3000.00")
                                        .investedAssets("10000.00")
                                        .unchosenProperty(property))
                        .build();

        assertThat(layout.route())
                .extracting(section -> rankSection(section).rank())
                .containsExactly(Rank.DIAMOND, Rank.MASTER, Rank.GRANDMASTER, Rank.LEGEND);
        List<PlanStep> steps =
                layout.route().stream()
                        .flatMap(section -> rankSection(section).steps().stream())
                        .toList();
        assertThat(steps).extracting(PlanStep::action).containsOnly("reach_livable");
        assertThat(steps)
                .extracting(PlanStep::target)
                .usingElementComparator(BigDecimal::compareTo)
                .containsExactly(
                        new BigDecimal("36000.00"),
                        new BigDecimal("108000.00"),
                        new BigDecimal("360000.00"),
                        new BigDecimal("900000.00"));
        assertThat(steps).extracting(PlanStep::partCount).containsOnly(1);
        assertThat(steps.getFirst().id()).isEqualTo("diamond:reach_livable");
        assertThat(steps.getFirst().current()).isEqualByComparingTo("10000.00");
        assertThat(steps.getFirst().hint()).isEqualTo("choose_primary_residence");
        assertThat(steps.getFirst().hintAccountId()).isEqualTo(property);
        assertThat(steps.subList(1, 4)).extracting(PlanStep::hint).containsOnlyNulls();
    }

    @Test
    void reachedRanksFoldIntoOneLine() {
        PlanLayout layout = planFor(aSilverPerson().spending("3000.00")).build();

        assertThat(layout.reached()).containsExactly(Rank.IRON, Rank.BRONZE, Rank.SILVER);
        assertThat(rankSection(layout.route().getFirst()).rank()).isEqualTo(Rank.GOLD);
        assertThat(layout.reachedSteps())
                .extracting(PlanStep::id)
                .containsExactly(
                        "iron:add_account",
                        "bronze:save_emergency_fund",
                        "silver:no_high_interest_debt");
        assertThat(layout.reachedSteps()).allMatch(PlanStep::done);
        assertThat(layout.route())
                .filteredOn(RankSection.class::isInstance)
                .extracting(section -> rankSection(section).rank())
                .doesNotContain(Rank.IRON, Rank.BRONZE, Rank.SILVER);
    }

    @Test
    void aGoalAfterAReachedRankLeadsTheRoute() {
        PlanInputsBuilder plan =
                planFor(aSilverPerson().spending("3000.00")).goal("Trip", "2000.00", Rank.BRONZE);

        PlanLayout layout = plan.build();

        GoalGap gap = goalGap(layout.route().get(0));
        assertThat(gap.goals()).hasSize(1);
        PlanStep goal = gap.goals().getFirst();
        assertThat(goal.action()).isEqualTo("goal");
        assertThat(goal.id()).isEqualTo(plan.goals().getFirst().id().toString());
        assertThat(goal.goal()).isEqualTo(plan.goals().getFirst());
        assertThat(goal.target()).isEqualByComparingTo("2000.00");
        assertThat(rankSection(layout.route().get(1)).rank()).isEqualTo(Rank.GOLD);
    }

    @Test
    void goalsKeepTheirGapAndOrder() {
        UUID car = UUID.randomUUID();
        PlanGoal afterGoldSecond = goal("Car", Rank.GOLD, 1, car);
        PlanGoal afterGoldFirst = goal("Move out", Rank.GOLD, 0, null);
        PlanGoal afterPlatinum = goal("House", Rank.PLATINUM, 0, null);
        PlanGoal afterIron = goal("Laptop", Rank.IRON, 0, null);
        PlanGoal beforeEverything = goal("Gift", null, 0, null);

        PlanLayout layout =
                planFor(aSilverPerson().spending("3000.00"))
                        .goal(afterGoldSecond)
                        .goal(afterPlatinum)
                        .goal(afterIron)
                        .goal(afterGoldFirst)
                        .goal(beforeEverything)
                        .goalBalance(car, "1200.00")
                        .build();

        List<PlanSection> route = layout.route();
        assertThat(goalGap(route.get(0)).goals())
                .extracting(PlanStep::goal)
                .containsExactly(beforeEverything, afterIron);
        assertThat(rankSection(route.get(1)).rank()).isEqualTo(Rank.GOLD);
        GoalGap afterGold = goalGap(route.get(2));
        assertThat(afterGold.afterRank()).isEqualTo(Rank.GOLD);
        assertThat(afterGold.goals())
                .extracting(PlanStep::goal)
                .containsExactly(afterGoldFirst, afterGoldSecond);
        assertThat(afterGold.goals().get(0).current()).isNull();
        assertThat(afterGold.goals().get(1).current()).isEqualByComparingTo("1200.00");
        assertThat(rankSection(route.get(3)).rank()).isEqualTo(Rank.PLATINUM);
        assertThat(goalGap(route.get(4)).goals())
                .extracting(PlanStep::goal)
                .containsExactly(afterPlatinum);
        assertThat(rankSection(route.get(5)).rank()).isEqualTo(Rank.DIAMOND);
    }

    @Test
    void atRiskStepsLeadTaggedKeeps() {
        PlanLayout layout =
                planFor(aGoldPerson().emergencyFund("800.00"))
                        .held(Rank.GOLD)
                        .atRisk(Rank.BRONZE, 9)
                        .build();

        RankSection first = rankSection(layout.route().getFirst());
        assertThat(first.rank()).isEqualTo(Rank.BRONZE);
        PlanStep step = first.steps().getFirst();
        assertThat(step.id()).isEqualTo("bronze:save_emergency_fund");
        assertThat(step.recovery()).isEqualTo("keeps");
        assertThat(step.daysLeft()).isEqualTo(9);
        // The tag names the rank at risk, not the lower rank whose step fixes it.
        assertThat(step.recoveryRank()).isEqualTo(Rank.GOLD);
        assertThat(layout.reached()).containsExactly(Rank.IRON, Rank.SILVER);
        // Gold fails too, but it isn't the cause: it waits in ladder order, untagged.
        assertThat(section(layout, Rank.GOLD).steps().getFirst().recovery()).isNull();
    }

    @Test
    void aRecoverySectionWithNoFailingStepIsStillMarkedRecovery() {
        // Bronze's fund is full, but the rank is at risk (say a linked account went stale), so
        // no step carries a tag: the section itself says it is the recovery.
        PlanLayout layout =
                planFor(aGoldPerson().emergencyFund("5000.00"))
                        .held(Rank.GOLD)
                        .atRisk(Rank.BRONZE, 9)
                        .goal("Gift", "300.00", null)
                        .build();

        RankSection first = rankSection(layout.route().getFirst());
        assertThat(first.rank()).isEqualTo(Rank.BRONZE);
        assertThat(first.steps()).allMatch(s -> s.recovery() == null);
        assertThat(first.recovery()).isTrue();
        assertThat(goalGap(layout.route().get(1)).goals()).hasSize(1);
        assertThat(
                        layout.route().stream()
                                .skip(1)
                                .filter(RankSection.class::isInstance)
                                .map(RankSection.class::cast))
                .noneMatch(RankSection::recovery);
    }

    @Test
    void recoveryGoesAboveGoals() {
        PlanLayout layout =
                planFor(aGoldPerson().emergencyFund("800.00"))
                        .held(Rank.GOLD)
                        .atRisk(Rank.BRONZE, 9)
                        .goal("Gift", "300.00", null)
                        .build();

        assertThat(rankSection(layout.route().get(0)).rank()).isEqualTo(Rank.BRONZE);
        assertThat(goalGap(layout.route().get(1)).goals()).hasSize(1);
        assertThat(rankSection(layout.route().get(2)).rank()).isEqualTo(Rank.GOLD);
    }

    @Test
    void afterADropStepsAreTaggedEarnsBack() {
        PlanLayout layout =
                planFor(aGoldPerson().emergencyFund("5000.00"))
                        .held(Rank.SILVER)
                        .droppedFrom(Rank.GOLD)
                        .goal("Gift", "300.00", Rank.SILVER)
                        .build();

        RankSection first = rankSection(layout.route().getFirst());
        assertThat(first.rank()).isEqualTo(Rank.GOLD);
        PlanStep step = first.steps().getFirst();
        assertThat(step.recovery()).isEqualTo("earns_back");
        assertThat(step.daysLeft()).isNull();
        assertThat(step.recoveryRank()).isEqualTo(Rank.GOLD);
        assertThat(goalGap(layout.route().get(1)).goals()).hasSize(1);
    }

    @Test
    void earnsBackNamesTheDroppedRankWhenALowerRankIsTheCause() {
        PlanLayout layout =
                planFor(aGoldPerson().emergencyFund("500.00"))
                        .held(Rank.SILVER)
                        .droppedFrom(Rank.GOLD)
                        .build();

        RankSection first = rankSection(layout.route().getFirst());
        assertThat(first.rank()).isEqualTo(Rank.BRONZE);
        PlanStep step = first.steps().getFirst();
        assertThat(step.recovery()).isEqualTo("earns_back");
        assertThat(step.recoveryRank()).isEqualTo(Rank.GOLD);
        // Untagged steps name no rank.
        assertThat(section(layout, Rank.GOLD).steps().getFirst().recoveryRank()).isNull();
    }

    @Test
    void theOneEmergencyFundAccountIsNamedOnItsStep() {
        UUID ally = UUID.randomUUID();
        PlanLayout one = planFor(aSilverPerson().spending("3000.00").account(fund(ally))).build();
        PlanLayout two =
                planFor(
                                aSilverPerson()
                                        .spending("3000.00")
                                        .account(fund(ally))
                                        .account(fund(UUID.randomUUID())))
                        .build();

        PlanStep step = section(one, Rank.GOLD).steps().getFirst();
        assertThat(step.accountId()).isEqualTo(ally);
        // The step id stays the same, so a named fund doesn't make it a different step.
        assertThat(step.id()).isEqualTo("gold:save_emergency_fund");
        // With two funds there is no one account to name.
        assertThat(section(two, Rank.GOLD).steps().getFirst().accountId()).isNull();
    }

    @Test
    void spendingLessGoesAboveRecoveryAndGoals() {
        PlanInputsBuilder inputs =
                planFor(aGoldPerson().emergencyFund("800.00"))
                        .held(Rank.GOLD)
                        .atRisk(Rank.BRONZE, 9)
                        .goal("Gift", "300.00", null);
        PlanLayout without = inputs.build();

        PlanLayout layout = inputs.overspending().build();

        assertThat(without.cashFlowBlocked()).isFalse();
        assertThat(layout.cashFlowBlocked()).isTrue();
        assertThat(layout.route().getFirst()).isInstanceOf(CashFlowSection.class);
        PlanStep step = ((CashFlowSection) layout.route().getFirst()).step();
        assertThat(step.id()).isEqualTo("cash_flow:spend_less_than_income");
        assertThat(step.action()).isEqualTo("spend_less_than_income");
        assertThat(step.rank()).isNull();
        assertThat(step.goal()).isNull();
        assertThat(step.partIndex()).isZero();
        assertThat(step.partCount()).isZero();
        assertThat(step.done()).isFalse();
        assertThat(step.current()).isEqualByComparingTo("3000.00");
        assertThat(step.target()).isEqualByComparingTo("2500.00");
        // The rest of the route is the same, recovery still ahead of the goal.
        assertThat(layout.route().subList(1, layout.route().size())).isEqualTo(without.route());
        assertThat(rankSection(layout.route().get(1)).recovery()).isTrue();
        assertThat(goalGap(layout.route().get(2)).goals()).hasSize(1);
        assertThat(layout.reached()).isEqualTo(without.reached());
    }

    private static RankFacts.FactAccount fund(UUID id) {
        return new RankFacts.FactAccount(id, AccountKind.CASH, true, true, false);
    }

    private static RankFactsBuilder twoCards() {
        return anIronPerson()
                .emergencyFund("1000.00")
                .debt(DISCOVER, CARD, "1180.00", "24.990")
                .debt(CAPITAL_ONE, CARD, "1520.00", "29.990");
    }

    private static PlanGoal goal(String name, Rank afterRank, int position, UUID accountId) {
        return new PlanGoal(
                UUID.randomUUID(),
                name,
                new BigDecimal("5000.00"),
                null,
                accountId,
                afterRank,
                position);
    }

    private static RankFacts withDebts(RankFacts facts, List<RankFacts.Debt> debts) {
        return new RankFacts(
                facts.hasCountedAccount(),
                facts.hasEmergencyFundAccount(),
                facts.emergencyFund(),
                debts,
                facts.monthlySpending(),
                facts.monthlySpendingWithoutDebtPayments(),
                facts.accounts(),
                facts.investedAssets(),
                facts.investedAssetsAverage(),
                facts.unchosenPropertyId(),
                facts.unlinkedRentalId());
    }

    private static RankSection section(PlanLayout layout, Rank rank) {
        return layout.route().stream()
                .filter(RankSection.class::isInstance)
                .map(RankSection.class::cast)
                .filter(section -> section.rank() == rank)
                .findFirst()
                .orElseThrow(() -> new AssertionError(rank + " is not in the route"));
    }

    private static List<PlanStep> allSteps(PlanLayout layout) {
        Stream<PlanStep> route =
                layout.route().stream()
                        .flatMap(
                                section ->
                                        switch (section) {
                                            case RankSection rank -> rank.steps().stream();
                                            case GoalGap gap -> gap.goals().stream();
                                            case CashFlowSection cash -> Stream.of(cash.step());
                                        });
        return Stream.concat(layout.reachedSteps().stream(), route).toList();
    }

    private static RankSection rankSection(PlanSection section) {
        assertThat(section).isInstanceOf(RankSection.class);
        return (RankSection) section;
    }

    private static GoalGap goalGap(PlanSection section) {
        assertThat(section).isInstanceOf(GoalGap.class);
        return (GoalGap) section;
    }

    // --- life events ---

    private static PlanStep eventStep(String amount, String date, String change, UUID account) {
        PlanGoal event =
                new PlanGoal(
                        UUID.randomUUID(),
                        "Event",
                        new BigDecimal(amount),
                        LocalDate.parse(date),
                        account,
                        null,
                        0,
                        LifeEventPreset.CUSTOM,
                        new BigDecimal(change),
                        null);
        PlanInputsBuilder plan = planFor(aSilverPerson()).goal(event);
        if (account != null) {
            plan.goalBalance(account, "800.00");
        }
        return goalGap(plan.build().route().getFirst()).goals().getFirst();
    }

    // Today is December 11: September's event has October and November behind it, October's
    // doesn't.
    @Test
    void anEventWithNothingToSaveIsDoneOnceItsChangeRetires() {
        PlanStep counting = eventStep("0.00", "2026-10-01", "-900.00", null);
        PlanStep retired = eventStep("0.00", "2026-09-30", "-900.00", null);

        assertThat(counting.done()).isFalse();
        assertThat(counting.current()).isNull();
        assertThat(counting.target()).isEqualTo("0.00");
        assertThat(counting.isPureCostChange()).isTrue();
        assertThat(retired.done()).isTrue();
        assertThat(retired.current()).isNull();
    }

    @Test
    void anEventWithSomethingToSaveIsDoneOnceItIsSaved() {
        UUID savings = UUID.randomUUID();

        assertThat(eventStep("800.00", "2027-06-01", "900.00", savings).done()).isTrue();
        // Its change has retired, but the money isn't there.
        PlanStep unsaved = eventStep("800.01", "2026-01-01", "900.00", savings);
        assertThat(unsaved.done()).isFalse();
        assertThat(unsaved.current()).isEqualTo("800.00");
        assertThat(unsaved.isPureCostChange()).isFalse();
    }
}
