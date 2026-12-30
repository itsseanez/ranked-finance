package com.rankedfinance.ranks;

import static com.rankedfinance.ranks.RankFactsBuilder.aBronzePerson;
import static com.rankedfinance.ranks.RankFactsBuilder.aDiamondPerson;
import static com.rankedfinance.ranks.RankFactsBuilder.aGoldPerson;
import static com.rankedfinance.ranks.RankFactsBuilder.aLegendPerson;
import static com.rankedfinance.ranks.RankFactsBuilder.aPersonWithNothing;
import static com.rankedfinance.ranks.RankFactsBuilder.aPlatinumPerson;
import static com.rankedfinance.ranks.RankFactsBuilder.aSilverPerson;
import static com.rankedfinance.ranks.RankFactsBuilder.anIronPerson;
import static org.assertj.core.api.Assertions.assertThat;

import com.rankedfinance.accounts.AccountKind;
import com.rankedfinance.accounts.DebtType;
import com.rankedfinance.ranks.RankBuffer.Day;
import com.rankedfinance.ranks.RankRepository.Change;
import com.rankedfinance.ranks.RankRepository.HistoryEntry;
import com.rankedfinance.ranks.RankRepository.State;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;

/** The response is built by a pure method: stored rows and today's result in, the page out. */
class RankServiceTest {

    private static final RankRules RULES = TestRankRules.shipped();
    private static final LocalDate SINCE = LocalDate.of(2026, 9, 1);
    private static final UUID CONNECTION_ID = UUID.randomUUID();

    private static RanksResponse response(Rank held, RankFactsBuilder person) {
        return response(held, List.of(), List.of(), person);
    }

    private static RanksResponse response(
            Rank held, List<Day> days, List<HistoryEntry> history, RankFactsBuilder person) {
        return response(held, days, history, person, Map.of());
    }

    private static RanksResponse response(
            Rank held,
            List<Day> days,
            List<HistoryEntry> history,
            RankFactsBuilder person,
            Map<UUID, AtRiskAccountView> accounts) {
        Optional<State> state =
                Optional.ofNullable(held).map(rank -> new State(Optional.of(rank), SINCE));
        return RankService.response(
                state,
                days,
                TestDays.allDays(days),
                history,
                Set.of(),
                RankEvaluator.evaluate(person.build(), RULES),
                unknownProjections(),
                RULES,
                "USD",
                accounts);
    }

    private static Map<Rank, Projection> unknownProjections() {
        Map<Rank, Projection> projections = new java.util.EnumMap<>(Rank.class);
        for (Rank rank : Rank.values()) {
            projections.put(rank, new Projection(ProjectionOutcome.UNKNOWN, null));
        }
        return projections;
    }

    @Test
    void aRankThatComesWithALowerOneNamesIt() {
        Map<Rank, Projection> projections = unknownProjections();
        projections.put(
                Rank.DIAMOND,
                new Projection(ProjectionOutcome.PROJECTED, SINCE.plusMonths(6), Rank.PLATINUM));
        RanksResponse response =
                RankService.response(
                        Optional.empty(),
                        List.of(),
                        Map.of(),
                        List.of(),
                        Set.of(),
                        RankEvaluator.evaluate(
                                RankFactsBuilder.aPersonWithNothing().build(), RULES),
                        projections,
                        RULES,
                        "USD",
                        Map.of());

        assertThat(view(response, Rank.DIAMOND).unlocksWith()).isEqualTo("platinum");
        assertThat(view(response, Rank.GOLD).unlocksWith()).isNull();
    }

    // Its color is the household's to pick from then on, even after the rank is lost.
    @Test
    void aRankIsUnlockedOnceTheHouseholdHasHeldIt() {
        RanksResponse response =
                RankService.response(
                        Optional.of(new State(Optional.of(Rank.SILVER), SINCE)),
                        List.of(),
                        Map.of(),
                        List.of(),
                        Set.of(Rank.IRON, Rank.BRONZE, Rank.SILVER, Rank.GOLD),
                        RankEvaluator.evaluate(aSilverPerson().build(), RULES),
                        unknownProjections(),
                        RULES,
                        "USD",
                        Map.of());

        assertThat(response.ladder().stream().filter(RankView::unlocked).map(RankView::key))
                .containsExactly("iron", "bronze", "silver", "gold");
    }

    /**
     * A held rank waits on nothing, unless it is at risk: Diamond's own number is still met, but it
     * stays only with the lower rank its projection names.
     */
    @Test
    void aHeldRankNamesTheLowerOneItWaitsForOnlyWhileAtRisk() {
        assertThat(view(legendWaitingOnPlatinum(List.of()), Rank.DIAMOND).unlocksWith()).isNull();

        RanksResponse slipped = legendWaitingOnPlatinum(days(2, Rank.SILVER, 20, Rank.LEGEND));
        assertThat(slipped.atRisk().rank()).isEqualTo("legend");
        assertThat(view(slipped, Rank.DIAMOND).state()).isEqualTo("reached");
        assertThat(view(slipped, Rank.DIAMOND).unlocksWith()).isEqualTo("platinum");
    }

    private static RanksResponse legendWaitingOnPlatinum(List<Day> days) {
        Map<Rank, Projection> projections = unknownProjections();
        projections.put(
                Rank.DIAMOND, new Projection(ProjectionOutcome.UNKNOWN, null, Rank.PLATINUM));
        return RankService.response(
                Optional.of(new State(Optional.of(Rank.LEGEND), SINCE)),
                days,
                TestDays.allDays(days),
                List.of(),
                Set.of(),
                RankEvaluator.evaluate(aDiamondPerson().emergencyFund("8600.00").build(), RULES),
                projections,
                RULES,
                "USD",
                Map.of());
    }

    private static RankView view(RanksResponse response, Rank rank) {
        return response.ladder().get(rank.ordinal());
    }

    private static ProgressView progress(RanksResponse response, Rank rank) {
        return view(response, rank).progress();
    }

    private static ProgressView target(String current, String target, int percent) {
        return new ProgressView("target", current, target, percent, null, null);
    }

    private static ProgressView remaining(int count, String amount) {
        return new ProgressView("remaining", null, null, null, count, amount);
    }

    private static final ProgressView NONE = new ProgressView("none", null, null, null, null, null);

    /**
     * Newest first: {@code newest} days with every rule up to one rank met, then older days up to
     * another.
     */
    private static List<Day> days(int newest, Rank rank, int older, Rank before) {
        List<Day> days = new ArrayList<>();
        days.addAll(TestDays.run(rank, newest));
        days.addAll(TestDays.run(before, older));
        return days;
    }

    @Test
    void ladderStatesFollowTheHeldRank() {
        RanksResponse response = response(Rank.SILVER, aSilverPerson());

        assertThat(response.rank()).isEqualTo("silver");
        assertThat(response.since()).isEqualTo(SINCE);
        assertThat(response.currency()).isEqualTo("USD");
        assertThat(response.growth()).isEqualTo("0.07");
        assertThat(response.ladder())
                .extracting(RankView::key)
                .containsExactly(
                        "iron",
                        "bronze",
                        "silver",
                        "gold",
                        "platinum",
                        "diamond",
                        "master",
                        "grandmaster",
                        "legend");
        assertThat(response.ladder())
                .extracting(RankView::state)
                .containsExactly(
                        "reached",
                        "reached",
                        "reached",
                        "in_progress",
                        "next",
                        "locked",
                        "locked",
                        "locked",
                        "locked");
        assertThat(view(response, Rank.GRANDMASTER).name()).isEqualTo("Grandmaster");
    }

    @Test
    void theTopOfTheLadderHasNothingInProgress() {
        RanksResponse grandmaster = response(Rank.GRANDMASTER, aLegendPerson());
        RanksResponse legend = response(Rank.LEGEND, aLegendPerson());

        assertThat(grandmaster.ladder())
                .extracting(RankView::state)
                .endsWith("reached", "in_progress");
        assertThat(legend.ladder()).extracting(RankView::state).containsOnly("reached");
    }

    @Test
    void unrankedShowsIronInProgress() {
        RanksResponse response = response(null, aPersonWithNothing());

        assertThat(response.rank()).isNull();
        assertThat(response.since()).isNull();
        assertThat(response.atRisk()).isNull();
        assertThat(response.history()).isEmpty();
        assertThat(response.ladder())
                .extracting(RankView::state)
                .containsExactly(
                        "in_progress",
                        "next",
                        "locked",
                        "locked",
                        "locked",
                        "locked",
                        "locked",
                        "locked",
                        "locked");
        assertThat(progress(response, Rank.IRON)).isEqualTo(NONE);
    }

    /** A user who lost every rank has a stored state with no rank in it. */
    @Test
    void aUserWhoLostEveryRankIsUnranked() {
        RanksResponse response =
                RankService.response(
                        Optional.of(new State(Optional.empty(), SINCE)),
                        days(14, null, 0, null),
                        TestDays.allDays(days(14, null, 0, null)),
                        List.of(new HistoryEntry(SINCE, Optional.empty(), Change.DROPPED, false)),
                        Set.of(),
                        RankEvaluator.evaluate(aPersonWithNothing().build(), RULES),
                        unknownProjections(),
                        RULES,
                        "USD",
                        Map.of());

        assertThat(response.rank()).isNull();
        assertThat(response.since()).isNull();
        assertThat(response.atRisk()).isNull();
        assertThat(view(response, Rank.IRON).state()).isEqualTo("in_progress");
        assertThat(response.history())
                .containsExactly(new RankHistoryEntry(SINCE, null, "dropped", false));
    }

    @Test
    void paramsAreTheDefinitionNumbersAsStrings() {
        RanksResponse response = response(Rank.SILVER, aSilverPerson());

        assertThat(view(response, Rank.IRON).params()).isEmpty();
        assertThat(view(response, Rank.BRONZE).params())
                .isEqualTo(Map.of("emergencyFund", "1000.00"));
        assertThat(view(response, Rank.SILVER).params()).isEqualTo(Map.of("maxApr", "8.000"));
        assertThat(view(response, Rank.PLATINUM).params())
                .isEqualTo(Map.of("coverBelowApr", "5.000"));
        // No spending history yet, so no computed target.
        assertThat(view(response, Rank.DIAMOND).params())
                .isEqualTo(Map.of("spendingMultiple", "1"));
    }

    @Test
    void diamondToGrandmasterCarryTheirComputedTargets() {
        // 3,000.00 a month without debt payments: 1, 3, and 10 years of it.
        RanksResponse response = response(Rank.PLATINUM, aDiamondPerson().investedAssets("0.00"));

        assertThat(view(response, Rank.DIAMOND).params())
                .isEqualTo(Map.of("spendingMultiple", "1", "target", "36000.00"));
        assertThat(view(response, Rank.MASTER).params())
                .isEqualTo(Map.of("spendingMultiple", "3", "target", "108000.00"));
        assertThat(view(response, Rank.GRANDMASTER).params())
                .isEqualTo(Map.of("spendingMultiple", "10", "target", "360000.00"));
    }

    @Test
    void goldCarriesItsComputedTarget() {
        // 3 x 2,345.67 a month.
        RanksResponse known = response(Rank.SILVER, aSilverPerson().spending("2345.67"));
        RanksResponse unknown = response(Rank.SILVER, aSilverPerson());

        assertThat(view(known, Rank.GOLD).params())
                .isEqualTo(
                        Map.of(
                                "spendingMonths", "3",
                                "averageMonths", "12",
                                "minMonths", "2",
                                "target", "7037.01"));
        assertThat(view(known, Rank.GOLD).progress()).isEqualTo(target("1000.00", "7037.01", 14));
        assertThat(view(known, Rank.GOLD).lockedReason()).isNull();

        assertThat(view(unknown, Rank.GOLD).params())
                .isEqualTo(Map.of("spendingMonths", "3", "averageMonths", "12", "minMonths", "2"));
        assertThat(view(unknown, Rank.GOLD).progress()).isEqualTo(NONE);
        assertThat(view(unknown, Rank.GOLD).lockedReason()).isEqualTo("needs_spending_history");
    }

    @Test
    void legendCarriesItsComputedTarget() {
        // 25 x 12 x 3,000.00 a month.
        RanksResponse known = response(Rank.GRANDMASTER, aLegendPerson());
        RanksResponse unknown =
                response(Rank.GRANDMASTER, aLegendPerson().noSpendingWithoutDebtPayments());

        assertThat(view(known, Rank.LEGEND).params())
                .isEqualTo(
                        Map.of(
                                "spendingMultiple", "25",
                                "growth", "0.07",
                                "preTaxDiscount", "0.15",
                                "target", "900000.00"));
        assertThat(view(unknown, Rank.LEGEND).params())
                .isEqualTo(
                        Map.of(
                                "spendingMultiple", "25",
                                "growth", "0.07",
                                "preTaxDiscount", "0.15"));
        assertThat(view(unknown, Rank.LEGEND).lockedReason()).isEqualTo("needs_spending_history");
    }

    @Test
    void lockedReasonsAreCarriedThrough() {
        RanksResponse response =
                response(Rank.IRON, anIronPerson().debtWithNoApr(DebtType.OTHER, "200.00"));

        assertThat(view(response, Rank.IRON).lockedReason()).isNull();
        assertThat(view(response, Rank.BRONZE).lockedReason()).isEqualTo("choose_emergency_fund");
        assertThat(view(response, Rank.SILVER).lockedReason()).isEqualTo("enter_apr");
        assertThat(view(response, Rank.PLATINUM).lockedReason()).isEqualTo("enter_apr");
    }

    @Test
    void percentIsFlooredAndCapped() {
        assertThat(progress(response(Rank.IRON, anIronPerson().emergencyFund("0.00")), Rank.BRONZE))
                .isEqualTo(target("0.00", "1000.00", 0));
        // 99.999% is not 100%.
        assertThat(
                        progress(
                                response(Rank.IRON, anIronPerson().emergencyFund("999.99")),
                                Rank.BRONZE))
                .isEqualTo(target("999.99", "1000.00", 99));
        assertThat(
                        progress(
                                response(Rank.IRON, anIronPerson().emergencyFund("1000.00")),
                                Rank.BRONZE))
                .isEqualTo(target("1000.00", "1000.00", 100));
        assertThat(
                        progress(
                                response(Rank.IRON, anIronPerson().emergencyFund("2500.00")),
                                Rank.BRONZE))
                .isEqualTo(target("2500.00", "1000.00", 100));
        // 1 / 3 and 2 / 3 of Diamond's 36,000.00 (a year of 3,000.00 a month) round down.
        assertThat(progress(response(Rank.IRON, spendsThreeThousand("12000.00")), Rank.DIAMOND))
                .isEqualTo(target("12000.00", "36000.00", 33));
        assertThat(progress(response(Rank.IRON, spendsThreeThousand("24000.00")), Rank.DIAMOND))
                .isEqualTo(target("24000.00", "36000.00", 66));
    }

    @Test
    void percentIsNeverBelowZero() {
        // A rental under water can make the invested total negative.
        RanksResponse response = response(Rank.IRON, spendsThreeThousand("-5000.00"));

        assertThat(progress(response, Rank.DIAMOND)).isEqualTo(target("-5000.00", "36000.00", 0));
    }

    private static RankFactsBuilder spendsThreeThousand(String investedAssets) {
        return anIronPerson().spendingWithoutDebtPayments("3000.00").investedAssets(investedAssets);
    }

    @Test
    void percentOfAZeroTargetFollowsTheRule() {
        // Legend with no spending at all: met with a counted account, not met without one.
        RanksResponse met = response(Rank.IRON, anIronPerson().spendingWithoutDebtPayments("0.00"));
        RanksResponse notMet =
                response(null, aPersonWithNothing().spendingWithoutDebtPayments("0.00"));

        assertThat(progress(met, Rank.LEGEND)).isEqualTo(target("0.00", "0.00", 100));
        assertThat(progress(notMet, Rank.LEGEND)).isEqualTo(target("0.00", "0.00", 0));
    }

    @Test
    void silverShowsWhatIsLeft() {
        RanksResponse response = response(Rank.BRONZE, aBronzePerson());

        assertThat(progress(response, Rank.SILVER)).isEqualTo(remaining(1, "500.00"));
        assertThat(view(response, Rank.SILVER).state()).isEqualTo("in_progress");
    }

    @Test
    void platinumShowsTheDebtLeft() {
        RanksResponse response =
                response(Rank.GOLD, aPlatinumPerson().debt(DebtType.OTHER, "10.00", "6.000"));

        assertThat(progress(response, Rank.PLATINUM)).isEqualTo(remaining(1, "10.00"));
    }

    @Test
    void atRiskIsReportedWithDaysLeft() {
        RankFactsBuilder short200 = aBronzePerson().emergencyFund("800.00");

        RanksResponse twoDaysIn =
                response(Rank.BRONZE, days(2, Rank.IRON, 12, Rank.BRONZE), List.of(), short200);
        RanksResponse lastDay =
                response(Rank.BRONZE, days(13, Rank.IRON, 1, Rank.BRONZE), List.of(), short200);

        assertThat(twoDaysIn.atRisk())
                .isEqualTo(
                        new AtRiskView(
                                "bronze",
                                12,
                                "bronze",
                                target("800.00", "1000.00", 80),
                                null,
                                List.of()));
        assertThat(lastDay.atRisk().daysLeft()).isEqualTo(1);
        // Still held, so still shown as reached.
        assertThat(view(twoDaysIn, Rank.BRONZE).state()).isEqualTo("reached");
    }

    // Ranks stack, so a rank is usually at risk because a lower one slipped: the fix is there.
    @Test
    void atRiskShowsTheLowerRankThatSlipped() {
        // Invested assets are well past Diamond's line, but the emergency fund dipped under Gold's.
        RankFactsBuilder dipped =
                aDiamondPerson().investedAssets("150000.00").emergencyFund("8600.00");

        RanksResponse response =
                response(Rank.DIAMOND, days(2, Rank.SILVER, 12, Rank.DIAMOND), List.of(), dipped);

        assertThat(response.atRisk())
                .isEqualTo(
                        new AtRiskView(
                                "diamond",
                                12,
                                "gold",
                                target("8600.00", "9000.00", 95),
                                null,
                                List.of()));
    }

    @Test
    void atRiskNamesTheLowestRankThatSlipped() {
        // Both Bronze's and Gold's lines are missed. Bronze is where it starts (causeRank), but
        // keeping Diamond takes the fund to Gold's line, so that is the progress shown.
        RankFactsBuilder dipped =
                aDiamondPerson().investedAssets("150000.00").emergencyFund("400.00");

        RanksResponse response =
                response(Rank.DIAMOND, days(1, Rank.IRON, 13, Rank.DIAMOND), List.of(), dipped);

        assertThat(response.atRisk())
                .isEqualTo(
                        new AtRiskView(
                                "diamond",
                                13,
                                "bronze",
                                target("400.00", "9000.00", 4),
                                null,
                                List.of()));
    }

    // The stored days can be older than today's numbers. With nothing left to fix, the warning
    // shows the rank at risk itself.
    @Test
    void atRiskPointsAtItsOwnRankWhenNothingBelowIsUnmet() {
        RanksResponse response =
                response(
                        Rank.BRONZE,
                        days(2, Rank.IRON, 12, Rank.BRONZE),
                        List.of(),
                        aBronzePerson());

        assertThat(response.atRisk())
                .isEqualTo(
                        new AtRiskView(
                                "bronze",
                                12,
                                "bronze",
                                target("1000.00", "1000.00", 100),
                                null,
                                List.of()));
    }

    // A debt with no APR: Silver is unverified, and the fix is to enter the rate.
    @Test
    void aMissingAprPutsTheRankAtRiskWithItsReason() {
        RankFactsBuilder noApr = aGoldPerson().debtWithNoApr(DebtType.AUTO, "9000.00");
        List<Day> stored = days(3, Rank.BRONZE, 11, Rank.GOLD);

        RanksResponse gold = response(Rank.GOLD, stored, List.of(), noApr);
        RanksResponse silver = response(Rank.SILVER, stored, List.of(), noApr);

        assertThat(gold.atRisk())
                .isEqualTo(
                        new AtRiskView(
                                "gold",
                                11,
                                "silver",
                                remaining(1, "9000.00"),
                                "enter_apr",
                                List.of()));
        assertThat(silver.atRisk())
                .isEqualTo(
                        new AtRiskView(
                                "silver",
                                11,
                                "silver",
                                remaining(1, "9000.00"),
                                "enter_apr",
                                List.of()));
        // Still held, so still shown as reached, with the reason on the rank itself too.
        assertThat(view(silver, Rank.SILVER).state()).isEqualTo("reached");
        assertThat(view(silver, Rank.SILVER).lockedReason()).isEqualTo("enter_apr");
    }

    // The emergency fund under Bronze's line: Gold is kept and at risk. Bronze is where it starts,
    // but only Gold's line keeps Gold, so the amount shown is the way to Gold's line.
    @Test
    void aGoldHolderWithAShortEmergencyFundIsAtRiskOnBronze() {
        RanksResponse response =
                response(
                        Rank.GOLD,
                        days(3, Rank.IRON, 11, Rank.GOLD),
                        List.of(),
                        aGoldPerson().emergencyFund("800.00"));

        assertThat(response.rank()).isEqualTo("gold");
        assertThat(response.atRisk())
                .isEqualTo(
                        new AtRiskView(
                                "gold",
                                11,
                                "bronze",
                                target("800.00", "9000.00", 8),
                                null,
                                List.of()));
    }

    @Test
    void staleCauseListsTheAccountsToReconnect() {
        RankFactsBuilder stale = aGoldPerson().staleAccount(AccountKind.CASH, true);
        UUID staleId =
                RankEvaluator.evaluate(stale.build(), RULES)
                        .statuses()
                        .get(Rank.BRONZE)
                        .staleAccountIds()
                        .getFirst();
        UUID otherId = UUID.randomUUID();
        Map<UUID, AtRiskAccountView> accounts =
                Map.of(
                        staleId,
                                new AtRiskAccountView(
                                        staleId, "Everyday", "Test Credit Union", CONNECTION_ID),
                        otherId,
                                new AtRiskAccountView(
                                        otherId, "Other", "Elsewhere", UUID.randomUUID()));

        RanksResponse response =
                response(Rank.GOLD, days(5, Rank.IRON, 9, Rank.GOLD), List.of(), stale, accounts);

        // Bronze is unverified, not failed, for 5 of its 14 days.
        assertThat(response.atRisk().causeRank()).isEqualTo("bronze");
        assertThat(response.atRisk().reason()).isEqualTo("reconnect_account");
        assertThat(response.atRisk().daysLeft()).isEqualTo(9);
        assertThat(response.atRisk().accounts())
                .containsExactly(
                        new AtRiskAccountView(
                                staleId, "Everyday", "Test Credit Union", CONNECTION_ID));
    }

    @Test
    void aprCauseHasNoAccounts() {
        RankFactsBuilder noApr = aGoldPerson().debtWithNoApr(DebtType.AUTO, "9000.00");

        RanksResponse response =
                response(
                        Rank.GOLD,
                        days(3, Rank.BRONZE, 11, Rank.GOLD),
                        List.of(),
                        noApr,
                        Map.of(UUID.randomUUID(), new AtRiskAccountView(null, "x", "y", null)));

        assertThat(response.atRisk().reason()).isEqualTo("enter_apr");
        assertThat(response.atRisk().accounts()).isEmpty();
    }

    // Gold is held; Diamond has counted down 10 days, Bronze 12: Bronze runs out first. Today only
    // Gold's line is missed, but the warning still names Bronze and shows Bronze's reason.
    @Test
    void theCauseCanDifferFromTheLowestUnmetRankToday() {
        List<Day> stored =
                TestDays.days(
                        TestDays.run(TestDays.day("MFMMMF"), 10),
                        TestDays.run(TestDays.day("MFMMMM"), 2),
                        TestDays.run(Rank.DIAMOND, 5));
        RankFactsBuilder person =
                aDiamondPerson().investedAssets("150000.00").emergencyFund("5000.00");

        RanksResponse response = response(Rank.DIAMOND, stored, List.of(), person);

        assertThat(response.atRisk().causeRank()).isEqualTo("bronze");
        assertThat(response.atRisk().daysLeft()).isEqualTo(2);
        assertThat(response.atRisk().reason()).isNull();
        // Bronze's measure is the emergency fund; keeping Diamond takes it to Gold's line.
        assertThat(response.atRisk().shortfall()).isEqualTo(target("5000.00", "9000.00", 55));
    }

    // The stored days lag today's numbers: Bronze is met today, so it carries no reason, and the
    // stale account that unverifies Silver is not listed because Bronze is the cause.
    @Test
    void accountsAreEmptyUnlessTheCauseNeedsAReconnect() {
        RankFactsBuilder person = aGoldPerson().staleAccount(AccountKind.DEBT, false);
        UUID staleId =
                RankEvaluator.evaluate(person.build(), RULES)
                        .statuses()
                        .get(Rank.SILVER)
                        .staleAccountIds()
                        .getFirst();

        RanksResponse response =
                response(
                        Rank.GOLD,
                        days(2, Rank.IRON, 12, Rank.GOLD),
                        List.of(),
                        person,
                        Map.of(
                                staleId,
                                new AtRiskAccountView(staleId, "Card", "Bank", UUID.randomUUID())));

        assertThat(response.atRisk().causeRank()).isEqualTo("bronze");
        assertThat(response.atRisk().reason()).isNull();
        assertThat(response.atRisk().accounts()).isEmpty();
    }

    @Test
    void anUnmarkedEmergencyFundIsTheReasonToo() {
        RankFactsBuilder unmarked = aGoldPerson().emergencyFund("0.00").emergencyFundAccount(false);

        RanksResponse response =
                response(Rank.GOLD, days(2, Rank.IRON, 12, Rank.GOLD), List.of(), unmarked);

        assertThat(response.atRisk().causeRank()).isEqualTo("bronze");
        assertThat(response.atRisk().reason()).isEqualTo("choose_emergency_fund");
    }

    @Test
    void noRiskWhileTheNewestDayQualifies() {
        RanksResponse steady =
                response(Rank.BRONZE, days(14, Rank.BRONZE, 0, null), List.of(), aBronzePerson());
        // Recovered today after five days below.
        List<Day> recovered = new ArrayList<>(days(1, Rank.BRONZE, 5, Rank.IRON));
        recovered.addAll(days(8, Rank.BRONZE, 0, null));

        assertThat(steady.atRisk()).isNull();
        assertThat(response(Rank.BRONZE, recovered, List.of(), aBronzePerson()).atRisk()).isNull();
    }

    // Met today after a run of failing days: not a warning, but the page still says how many
    // failing days are left and how many met days clear the count.
    @Test
    void ranksResponseShowsPaused() {
        RanksResponse response =
                response(Rank.GOLD, days(5, Rank.GOLD, 12, Rank.SILVER), List.of(), aGoldPerson());

        assertThat(response.atRisk()).isNull();
        assertThat(response.paused()).isEqualTo(new PausedView("gold", "gold", 2, 9));
    }

    @Test
    void notPausedWhileAtRiskOrSteady() {
        RanksResponse atRisk =
                response(
                        Rank.BRONZE,
                        days(2, Rank.IRON, 12, Rank.BRONZE),
                        List.of(),
                        aBronzePerson());
        RanksResponse steady =
                response(Rank.BRONZE, days(14, Rank.BRONZE, 0, null), List.of(), aBronzePerson());

        assertThat(atRisk.paused()).isNull();
        assertThat(steady.paused()).isNull();
    }

    @Test
    void historyIsNewestFirst() {
        // The repository hands the rows over newest first; the response keeps that order.
        List<HistoryEntry> stored =
                List.of(
                        new HistoryEntry(
                                SINCE.plusDays(40), Optional.of(Rank.BRONZE), Change.EARNED, true),
                        new HistoryEntry(
                                SINCE.plusDays(20), Optional.of(Rank.IRON), Change.DROPPED, false),
                        new HistoryEntry(SINCE, Optional.of(Rank.BRONZE), Change.STARTED, false));

        RanksResponse response = response(Rank.BRONZE, List.of(), stored, aBronzePerson());

        assertThat(response.history())
                .containsExactly(
                        new RankHistoryEntry(SINCE.plusDays(40), "bronze", "earned", true),
                        new RankHistoryEntry(SINCE.plusDays(20), "iron", "dropped", false),
                        new RankHistoryEntry(SINCE, "bronze", "started", false));
    }

    @Test
    void everyRankCarriesItsGraceDays() {
        RanksResponse response = response(Rank.SILVER, aSilverPerson());

        for (Rank rank : Rank.values()) {
            assertThat(view(response, rank).graceDays())
                    .as("graceDays " + rank)
                    .isEqualTo(rank == Rank.LEGEND ? 30 : 14);
        }
    }

    /** A pace service whose estimate always fails, standing in for a bug in it. */
    private static final class FailingPace extends RankPaceService {
        FailingPace() {
            super(null, null, null, null);
        }

        @Override
        public Map<Rank, Projection> project(
                UUID householdId,
                RankFacts facts,
                RankResult result,
                LocalDate today,
                BigDecimal annualGrowth) {
            throw new IllegalStateException("estimate failed");
        }
    }

    @Test
    void aFailingProjectionStillBuildsThePage() {
        RankService service = service(new FailingPace(), null);
        // Iron, Bronze, and Gold's own rule are met, but a 24% card keeps Silver (and so Gold) from
        // being held.
        RankFacts facts = aGoldPerson().debt(DebtType.CARD, "500.00", "24.000").build();
        RankResult result = RankEvaluator.evaluate(facts, RULES);

        Map<Rank, Projection> projections =
                service.projections(UUID.randomUUID(), today(facts, result));
        RanksResponse response =
                RankService.response(
                        Optional.of(new State(Optional.of(Rank.BRONZE), SINCE)),
                        List.of(),
                        Map.of(),
                        List.of(),
                        Set.of(),
                        result,
                        projections,
                        RULES,
                        "USD",
                        Map.of());

        assertThat(response.ladder())
                .extracting(RankView::projection)
                .containsExactly(
                        "reached", "reached", "unknown", "unknown", "unknown", "unknown", "unknown",
                        "unknown", "unknown");
        assertThat(response.ladder()).extracting(RankView::projectedOn).containsOnlyNulls();
    }

    private static RankService service(RankPaceService pace, RankDates dates) {
        DefaultListableBeanFactory beans = new DefaultListableBeanFactory();
        if (dates != null) {
            beans.registerSingleton("dates", dates);
        }
        return new RankService(
                null, null, pace, null, null, beans.getBeanProvider(RankDates.class));
    }

    private static RankToday today(RankFacts facts, RankResult result) {
        return new RankToday(
                LocalDate.of(2026, 12, 11),
                facts,
                result,
                RULES,
                Optional.empty(),
                Optional.empty(),
                Optional.empty(),
                "USD",
                RankToday.Flows.none());
    }

    /** A pace estimate that marks every rank unknown but Iron, so it is easy to tell apart. */
    private static final class PaceOnly extends RankPaceService {
        PaceOnly() {
            super(null, null, null, null);
        }

        @Override
        public Map<Rank, Projection> project(
                UUID householdId,
                RankFacts facts,
                RankResult result,
                LocalDate today,
                BigDecimal annualGrowth) {
            Map<Rank, Projection> projections = unknownProjections();
            projections.put(Rank.IRON, new Projection(ProjectionOutcome.REACHED, null));
            return projections;
        }
    }

    private static Map<Rank, Projection> projectionsFrom(RankService service) {
        RankFacts facts = aSilverPerson().build();
        return service.projections(
                UUID.randomUUID(), today(facts, RankEvaluator.evaluate(facts, RULES)));
    }

    /** A pace estimate that remembers the growth rate it was asked to assume. */
    private static final class RecordingPace extends RankPaceService {
        BigDecimal growth;

        RecordingPace() {
            super(null, null, null, null);
        }

        @Override
        public Map<Rank, Projection> project(
                UUID householdId,
                RankFacts facts,
                RankResult result,
                LocalDate today,
                BigDecimal annualGrowth) {
            growth = annualGrowth;
            return unknownProjections();
        }
    }

    @Test
    void projectionsAssumeTheRankDataGrowth() {
        RecordingPace pace = new RecordingPace();
        RankService service = service(pace, (householdId, today) -> Optional.empty());
        RankFacts facts = aSilverPerson().build();

        service.projections(UUID.randomUUID(), today(facts, RankEvaluator.evaluate(facts, RULES)));

        assertThat(pace.growth).isEqualByComparingTo("0.07");
    }

    @Test
    void datesComeFromRankDatesWhenItAnswers() {
        Projection gold = new Projection(ProjectionOutcome.PROJECTED, LocalDate.of(2027, 3, 1));
        Map<Rank, Projection> planned = unknownProjections();
        planned.put(Rank.GOLD, gold);
        RankService service = service(new FailingPace(), (userId, today) -> Optional.of(planned));

        assertThat(projectionsFrom(service).get(Rank.GOLD)).isEqualTo(gold);
    }

    @Test
    void paceDatesWhenRankDatesIsEmpty() {
        RankService service = service(new PaceOnly(), (householdId, today) -> Optional.empty());

        assertThat(projectionsFrom(service).get(Rank.IRON).outcome())
                .isEqualTo(ProjectionOutcome.REACHED);
    }

    @Test
    void paceDatesWhenRankDatesThrows() {
        RankService service =
                service(
                        new PaceOnly(),
                        (userId, today) -> {
                            throw new IllegalStateException("plan broke");
                        });

        assertThat(projectionsFrom(service).get(Rank.IRON).outcome())
                .isEqualTo(ProjectionOutcome.REACHED);
    }

    @Test
    void droppedFromIsTheLatestDropStillAboveTheHeldRank() {
        List<HistoryEntry> history =
                List.of(
                        new HistoryEntry(
                                SINCE.plusDays(20),
                                Optional.of(Rank.SILVER),
                                Change.DROPPED,
                                false),
                        new HistoryEntry(SINCE, Optional.of(Rank.GOLD), Change.EARNED, false));

        assertThat(RankService.droppedFrom(history, Optional.of(Rank.SILVER))).contains(Rank.GOLD);
        assertThat(RankService.droppedFrom(history, Optional.of(Rank.GOLD))).isEmpty();
    }
}
