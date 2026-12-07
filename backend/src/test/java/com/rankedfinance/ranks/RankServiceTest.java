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

import com.rankedfinance.accounts.DebtType;
import com.rankedfinance.ranks.RankBuffer.Day;
import com.rankedfinance.ranks.RankRepository.Change;
import com.rankedfinance.ranks.RankRepository.HistoryEntry;
import com.rankedfinance.ranks.RankRepository.State;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/** The response is built by a pure method: stored rows and today's result in, the page out. */
class RankServiceTest {

    private static final RankRules RULES = TestRankRules.shipped();
    private static final LocalDate SINCE = LocalDate.of(2026, 9, 1);

    private static RanksResponse response(Rank held, RankFactsBuilder person) {
        return response(held, List.of(), List.of(), person);
    }

    private static RanksResponse response(
            Rank held, List<Day> days, List<HistoryEntry> history, RankFactsBuilder person) {
        Optional<State> state =
                Optional.ofNullable(held).map(rank -> new State(Optional.of(rank), SINCE));
        return RankService.response(
                state, days, history, RankEvaluator.evaluate(person.build(), RULES), RULES, "USD");
    }

    private static RankView view(RanksResponse response, Rank rank) {
        return response.ladder().get(rank.ordinal());
    }

    private static ProgressView progress(RanksResponse response, Rank rank) {
        return view(response, rank).progress();
    }

    private static ProgressView target(String current, String target, int percent) {
        return new ProgressView("target", current, target, percent, null, null, null, null);
    }

    private static ProgressView remaining(int count, String amount) {
        return new ProgressView("remaining", null, null, null, count, amount, null, null);
    }

    private static final ProgressView NONE =
            new ProgressView("none", null, null, null, null, null, null, null);

    /** Newest first: {@code newest} days at one rank, then older days at another. */
    private static List<Day> days(int newest, Rank rank, int older, Rank before) {
        List<Day> days = new ArrayList<>();
        days.addAll(Collections.nCopies(newest, Day.of(Optional.ofNullable(rank))));
        days.addAll(Collections.nCopies(older, Day.of(Optional.ofNullable(before))));
        return days;
    }

    @Test
    void ladderStatesFollowTheHeldRank() {
        RanksResponse response = response(Rank.SILVER, aSilverPerson());

        assertThat(response.rank()).isEqualTo("silver");
        assertThat(response.since()).isEqualTo(SINCE);
        assertThat(response.currency()).isEqualTo("USD");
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
                        List.of(new HistoryEntry(SINCE, Optional.empty(), Change.DROPPED, false)),
                        RankEvaluator.evaluate(aPersonWithNothing().build(), RULES),
                        RULES,
                        "USD");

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
        assertThat(view(response, Rank.SILVER).params())
                .isEqualTo(Map.of("maxApr", "8.000", "highInterestDropDays", "0"));
        assertThat(view(response, Rank.PLATINUM).params())
                .isEqualTo(
                        Map.of(
                                "coverBelowApr", "5.000",
                                "investedShare", "0.15",
                                "windowDays", "90"));
        assertThat(view(response, Rank.DIAMOND).params())
                .isEqualTo(Map.of("netWorth", "100000.00"));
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
                                "medianMonths", "6",
                                "minMonths", "2",
                                "target", "7037.01"));
        assertThat(view(known, Rank.GOLD).progress()).isEqualTo(target("1000.00", "7037.01", 14));
        assertThat(view(known, Rank.GOLD).lockedReason()).isNull();

        assertThat(view(unknown, Rank.GOLD).params())
                .isEqualTo(Map.of("spendingMonths", "3", "medianMonths", "6", "minMonths", "2"));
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
                .isEqualTo(Map.of("spendingMultiple", "25", "target", "900000.00"));
        assertThat(view(unknown, Rank.LEGEND).params()).isEqualTo(Map.of("spendingMultiple", "25"));
        assertThat(view(unknown, Rank.LEGEND).lockedReason()).isEqualTo("needs_spending_history");
    }

    @Test
    void lockedReasonsAreCarriedThrough() {
        RanksResponse response =
                response(Rank.IRON, anIronPerson().debtWithNoApr(DebtType.OTHER, "200.00"));

        assertThat(view(response, Rank.IRON).lockedReason()).isNull();
        assertThat(view(response, Rank.BRONZE).lockedReason()).isEqualTo("choose_emergency_fund");
        assertThat(view(response, Rank.SILVER).lockedReason()).isEqualTo("enter_apr");
        assertThat(view(response, Rank.PLATINUM).lockedReason()).isEqualTo("needs_income");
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
        // 1 / 3 and 2 / 3 of 100,000.00 round down.
        assertThat(progress(response(Rank.IRON, anIronPerson().netWorth("33333.33")), Rank.DIAMOND))
                .isEqualTo(target("33333.33", "100000.00", 33));
        assertThat(progress(response(Rank.IRON, anIronPerson().netWorth("66666.67")), Rank.DIAMOND))
                .isEqualTo(target("66666.67", "100000.00", 66));
    }

    @Test
    void percentIsNeverBelowZero() {
        RanksResponse response = response(Rank.IRON, anIronPerson().netWorth("-5000.00"));

        assertThat(progress(response, Rank.DIAMOND)).isEqualTo(target("-5000.00", "100000.00", 0));
    }

    @Test
    void percentOfAZeroTargetFollowsTheRule() {
        // Legend with no spending at all: met with a counted account, not met without one.
        RanksResponse met = response(Rank.IRON, anIronPerson().spendingWithoutDebtPayments("0.00"));
        RanksResponse notMet =
                response(null, aPersonWithNothing().spendingWithoutDebtPayments("0.00"));
        // Platinum's invested part with no income: nothing can be reached yet.
        RanksResponse noIncome = response(Rank.GOLD, aGoldPerson().invested("3000.00"));

        assertThat(progress(met, Rank.LEGEND)).isEqualTo(target("0.00", "0.00", 100));
        assertThat(progress(notMet, Rank.LEGEND)).isEqualTo(target("0.00", "0.00", 0));
        assertThat(progress(noIncome, Rank.PLATINUM).invested())
                .isEqualTo(target("3000.00", "0.00", 0));
    }

    @Test
    void silverShowsWhatIsLeft() {
        RanksResponse response = response(Rank.BRONZE, aBronzePerson());

        assertThat(progress(response, Rank.SILVER)).isEqualTo(remaining(1, "500.00"));
        assertThat(view(response, Rank.SILVER).state()).isEqualTo("in_progress");
    }

    @Test
    void platinumShowsBothParts() {
        RanksResponse response =
                response(
                        Rank.GOLD,
                        aPlatinumPerson()
                                .invested("1500.00")
                                .debt(DebtType.OTHER, "10.00", "6.000"));

        assertThat(progress(response, Rank.PLATINUM))
                .isEqualTo(
                        new ProgressView(
                                "parts",
                                null,
                                null,
                                null,
                                null,
                                null,
                                remaining(1, "10.00"),
                                target("1500.00", "3000.00", 50)));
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
                                "bronze", 12, "bronze", target("800.00", "1000.00", 80), null));
        assertThat(lastDay.atRisk().daysLeft()).isEqualTo(1);
        // Still held, so still shown as reached.
        assertThat(view(twoDaysIn, Rank.BRONZE).state()).isEqualTo("reached");
    }

    // Ranks stack, so a rank is usually at risk because a lower one slipped: the fix is there.
    @Test
    void atRiskShowsTheLowerRankThatSlipped() {
        // Net worth is well past Diamond's line, but the emergency fund dipped under Gold's.
        RankFactsBuilder dipped = aDiamondPerson().netWorth("150000.00").emergencyFund("8600.00");

        RanksResponse response =
                response(Rank.DIAMOND, days(2, Rank.SILVER, 12, Rank.DIAMOND), List.of(), dipped);

        assertThat(response.atRisk())
                .isEqualTo(
                        new AtRiskView(
                                "diamond", 12, "gold", target("8600.00", "9000.00", 95), null));
    }

    @Test
    void atRiskNamesTheLowestRankThatSlipped() {
        // Both Bronze's and Gold's lines are missed. Bronze is where it starts (causeRank), but
        // keeping Diamond takes the fund to Gold's line, so that is the progress shown.
        RankFactsBuilder dipped = aDiamondPerson().netWorth("150000.00").emergencyFund("400.00");

        RanksResponse response =
                response(Rank.DIAMOND, days(1, Rank.IRON, 13, Rank.DIAMOND), List.of(), dipped);

        assertThat(response.atRisk())
                .isEqualTo(
                        new AtRiskView(
                                "diamond", 13, "bronze", target("400.00", "9000.00", 4), null));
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
                                "bronze", 12, "bronze", target("1000.00", "1000.00", 100), null));
    }

    // A debt with no APR: an ordinary day below Silver, and the fix is to enter the rate.
    @Test
    void aMissingAprPutsTheRankAtRiskWithItsReason() {
        RankFactsBuilder noApr = aGoldPerson().debtWithNoApr(DebtType.AUTO, "9000.00");
        List<Day> stored = days(3, Rank.BRONZE, 11, Rank.GOLD);

        RanksResponse gold = response(Rank.GOLD, stored, List.of(), noApr);
        RanksResponse silver = response(Rank.SILVER, stored, List.of(), noApr);

        assertThat(gold.atRisk())
                .isEqualTo(
                        new AtRiskView("gold", 11, "silver", remaining(1, "9000.00"), "enter_apr"));
        assertThat(silver.atRisk())
                .isEqualTo(
                        new AtRiskView(
                                "silver", 11, "silver", remaining(1, "9000.00"), "enter_apr"));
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
                        new AtRiskView("gold", 11, "bronze", target("800.00", "9000.00", 8), null));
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

    // A rank that is met but not yet held is being earned: the page shows the day count.
    @Test
    void aRankBeingEarnedCarriesItsDayCount() {
        // Held Iron; Bronze's line has been met for six stored days, today included.
        RanksResponse response =
                response(Rank.IRON, days(6, Rank.BRONZE, 8, Rank.IRON), List.of(), aBronzePerson());

        assertThat(view(response, Rank.BRONZE).earningDays()).isEqualTo(6);
        assertThat(view(response, Rank.BRONZE).earnDays()).isEqualTo(14);
        // Held ranks and ranks today's numbers don't reach have no count.
        assertThat(view(response, Rank.IRON).earningDays()).isNull();
        assertThat(view(response, Rank.SILVER).earningDays()).isNull();
        assertThat(view(response, Rank.DIAMOND).earningDays()).isNull();
    }

    @Test
    void eachRankBeingEarnedCountsItsOwnRun() {
        // Ten days at Bronze or better, the newest three of them at Gold.
        List<Day> stored = new ArrayList<>(days(3, Rank.GOLD, 7, Rank.BRONZE));
        stored.addAll(days(4, Rank.IRON, 0, null));

        RanksResponse response = response(Rank.IRON, stored, List.of(), aGoldPerson());

        assertThat(view(response, Rank.BRONZE).earningDays()).isEqualTo(10);
        assertThat(view(response, Rank.SILVER).earningDays()).isEqualTo(3);
        assertThat(view(response, Rank.GOLD).earningDays()).isEqualTo(3);
        assertThat(view(response, Rank.PLATINUM).earningDays()).isNull();
    }

    @Test
    void noDayCountUnlessTodayMeetsTheRankAndEveryRankBelow() {
        // Net worth is past Diamond's line, but the card keeps Silver away: nothing above Bronze
        // is being earned, whatever the stored days say.
        RanksResponse stacked =
                response(
                        Rank.BRONZE,
                        days(5, Rank.DIAMOND, 0, null),
                        List.of(),
                        aBronzePerson().netWorth("150000.00"));
        // Met today, but today's stored day isn't in yet: no count rather than "day 0".
        RanksResponse notStored =
                response(Rank.IRON, days(3, Rank.IRON, 0, null), List.of(), aBronzePerson());
        // A day with a debt that has no APR is not a day at Silver.
        RanksResponse noApr =
                response(
                        Rank.BRONZE,
                        days(1, Rank.BRONZE, 0, null),
                        List.of(),
                        aSilverPerson().debtWithNoApr(DebtType.AUTO, "900.00"));

        assertThat(view(stacked, Rank.DIAMOND).earningDays()).isNull();
        assertThat(view(stacked, Rank.SILVER).earningDays()).isNull();
        assertThat(view(notStored, Rank.BRONZE).earningDays()).isNull();
        assertThat(view(noApr, Rank.SILVER).earningDays()).isNull();
    }

    @Test
    void theFirstRankIsInstantSoItHasNoDayCount() {
        // Never ranked: the next evaluation starts the rank at once.
        RanksResponse never =
                response(null, days(1, Rank.BRONZE, 0, null), List.of(), aBronzePerson());
        // Lost every rank: Iron now takes its earn days like any other.
        RanksResponse lostAll =
                RankService.response(
                        Optional.of(new State(Optional.empty(), SINCE)),
                        days(2, Rank.IRON, 12, null),
                        List.of(),
                        RankEvaluator.evaluate(anIronPerson().build(), RULES),
                        RULES,
                        "USD");

        assertThat(view(never, Rank.IRON).earningDays()).isNull();
        assertThat(view(never, Rank.BRONZE).earningDays()).isNull();
        assertThat(view(lostAll, Rank.IRON).earningDays()).isEqualTo(2);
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
    void everyRankCarriesItsEarnAndDropDays() {
        RanksResponse response = response(Rank.SILVER, aSilverPerson());

        for (Rank rank : Rank.values()) {
            assertThat(view(response, rank).earnDays()).as("earnDays " + rank).isEqualTo(14);
            assertThat(view(response, rank).dropDays()).as("dropDays " + rank).isEqualTo(14);
        }
    }
}
