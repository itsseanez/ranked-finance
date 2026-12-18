package com.rankedfinance.ranks;

import static com.rankedfinance.accounts.DebtType.CARD;
import static com.rankedfinance.ranks.Rank.BRONZE;
import static com.rankedfinance.ranks.Rank.DIAMOND;
import static com.rankedfinance.ranks.Rank.GOLD;
import static com.rankedfinance.ranks.Rank.GRANDMASTER;
import static com.rankedfinance.ranks.Rank.IRON;
import static com.rankedfinance.ranks.Rank.LEGEND;
import static com.rankedfinance.ranks.Rank.PLATINUM;
import static com.rankedfinance.ranks.Rank.SILVER;
import static com.rankedfinance.ranks.RankFactsBuilder.aGoldPerson;
import static com.rankedfinance.ranks.TestDays.day;
import static com.rankedfinance.ranks.TestDays.days;
import static com.rankedfinance.ranks.TestDays.run;
import static org.assertj.core.api.Assertions.assertThat;

import com.rankedfinance.accounts.DebtType;
import com.rankedfinance.ranks.RankBuffer.AtRisk;
import com.rankedfinance.ranks.RankBuffer.Day;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * The timing policies on the shipped grace days: 14 for every rank and 30 for Legend. Promotion is
 * immediate once every rule up to the rank is met today; a held rank is lost only after its own
 * grace days of days that aren't met, counted back to the newest met day. Day lists read newest
 * first, and a day written as a string reads in ladder order (see {@link TestDays}).
 */
class RankBufferTest {

    private static final RankRules RULES = TestRankRules.shipped();
    private static final Rank NOTHING = null;

    private static Optional<Rank> next(Rank held, List<Day> days) {
        return RankBuffer.next(Optional.ofNullable(held), days, RULES);
    }

    private static Optional<AtRisk> atRisk(Rank held, List<Day> days) {
        return RankBuffer.atRisk(Optional.ofNullable(held), days, RULES);
    }

    // ---- The first rank ---------------------------------------------------------------------

    private static Stream<Arguments> firstRankIsTodaysMetPrefix() {
        return Stream.of(
                Arguments.of("MMMM", GOLD),
                Arguments.of("MMFMMMMMM", BRONZE),
                Arguments.of("MMUMMMMMM", BRONZE),
                Arguments.of("MMMMMMMMM", LEGEND),
                Arguments.of("UMMM", NOTHING),
                Arguments.of("", NOTHING));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource
    void firstRankIsTodaysMetPrefix(String today, Rank expected) {
        // Older days don't matter: the first rank is today's numbers.
        assertThat(next(NOTHING, days(List.of(day(today)), run(LEGEND, 20))))
                .isEqualTo(Optional.ofNullable(expected));
    }

    @Test
    void noDaysLeavesTheRankAsItIs() {
        assertThat(next(GOLD, List.of())).contains(GOLD);
        assertThat(next(NOTHING, List.of())).isEmpty();
    }

    // ---- Promotion --------------------------------------------------------------------------

    @Test
    void promotionIsImmediate() {
        assertThat(next(BRONZE, days(run(GOLD, 1), run(BRONZE, 30)))).contains(GOLD);
    }

    @Test
    void promotionClimbsOnlyWhileEachNextRuleIsMet() {
        // Platinum's rule isn't met, so Diamond's being met doesn't count.
        assertThat(next(BRONZE, days(List.of(day("MMMMFMMMM")), run(BRONZE, 5)))).contains(GOLD);
    }

    @Test
    void noPromotionWhileALowerRuleCountsDown() {
        Day bronzeFailed = day("MFMMMM");

        assertThat(next(GOLD, days(List.of(bronzeFailed), run(GOLD, 20)))).contains(GOLD);
    }

    @Test
    void unverifiedBlocksPromotion() {
        // Unverified above the held rank: it can't be newly earned.
        assertThat(next(GOLD, days(List.of(day("MMMMUMMMM")), run(GOLD, 20)))).contains(GOLD);
        // Unverified below it: that rule is counting down, so nothing above is earned.
        assertThat(next(GOLD, days(List.of(day("MUMMMMMMM")), run(GOLD, 20)))).contains(GOLD);
        assertThat(next(BRONZE, List.of(day("MMU")))).contains(BRONZE);
    }

    @Test
    void promotionComesTheDayTheLowerRuleIsMetAgain() {
        List<Day> days = days(run(DIAMOND, 1), run(day("MFMMMM"), 5), run(GOLD, 20));

        assertThat(next(GOLD, days)).contains(DIAMOND);
    }

    // ---- Grace ------------------------------------------------------------------------------

    @Test
    void dropAfterGraceDays() {
        assertThat(next(SILVER, days(run(BRONZE, 13), run(SILVER, 5)))).contains(SILVER);
        assertThat(next(SILVER, days(run(BRONZE, 14), run(SILVER, 5)))).contains(BRONZE);
    }

    @Test
    void legendGetsThirtyDays() {
        assertThat(next(LEGEND, days(run(GRANDMASTER, 29), run(LEGEND, 5)))).contains(LEGEND);
        assertThat(next(LEGEND, days(run(GRANDMASTER, 30), run(LEGEND, 5)))).contains(GRANDMASTER);
    }

    @Test
    void unverifiedDaysCountLikeFailed() {
        List<Day> days = days(run(day("MMU"), 7), run(day("MMF"), 7), run(SILVER, 5));

        assertThat(next(SILVER, days)).contains(BRONZE);
        assertThat(next(SILVER, days.subList(1, days.size()))).contains(SILVER);
    }

    @Test
    void metDayCancelsTheCountdown() {
        List<Day> days = days(run(BRONZE, 10), run(SILVER, 1), run(BRONZE, 10), run(SILVER, 5));

        assertThat(next(SILVER, days)).contains(SILVER);
        assertThat(atRisk(SILVER, days)).contains(new AtRisk(SILVER, SILVER, 4));
    }

    @Test
    void lowerRuleLostDropsEverythingAboveIt() {
        List<Day> days = days(run(day("MFMMMM"), 14), run(DIAMOND, 5));

        assertThat(next(DIAMOND, days)).contains(IRON);
    }

    @Test
    void eachRuleCountsItsOwnDays() {
        // Gold has failed 13 days, Silver the newest 12 of them, and Bronze the newest 2. None
        // reaches 14, so Gold is kept.
        List<Day> days =
                days(run(day("MFFF"), 2), run(day("MMFF"), 10), run(day("MMMF"), 1), run(GOLD, 5));

        assertThat(next(GOLD, days)).contains(GOLD);
        // One more day of Gold failing reaches its 14, while the lower rules are still in grace.
        List<Day> longer = days(List.of(day("MFFF")), days);
        assertThat(next(GOLD, longer)).contains(SILVER);
    }

    @Test
    void highInterestDebtGetsTheFullGrace() {
        // Through the evaluator, the way the daily job builds a day: a known 24% card is a
        // failed Silver like any other, with no shorter count.
        // A 6% loan keeps Platinum away.
        RankFactsBuilder gold = aGoldPerson().debt(DebtType.AUTO, "4000.00", "6.000");
        List<Day> days = new ArrayList<>(run(evaluated(gold), 20));
        Optional<Rank> held = RankBuffer.next(Optional.empty(), days, RULES);
        assertThat(held).contains(GOLD);
        Day withCard = evaluated(gold.debt(CARD, "500.00", "24.000"));
        assertThat(withCard.outcomes().get(SILVER)).isEqualTo(Outcome.FAILED);

        for (int d = 1; d <= 13; d++) {
            days.addFirst(withCard);
            held = RankBuffer.next(held, days, RULES);
            assertThat(held).as("day %d", d).contains(GOLD);
            assertThat(RankBuffer.atRisk(held, days, RULES))
                    .as("day %d", d)
                    .contains(new AtRisk(GOLD, SILVER, 14 - d));
        }
        days.addFirst(withCard);

        assertThat(RankBuffer.next(held, days, RULES)).contains(BRONZE);
    }

    // ---- Countdown and at risk --------------------------------------------------------------

    @Test
    void countdownIsTheNewestDaysNotMet() {
        List<Day> days = days(run(day("MU"), 2), run(day("MF"), 3), run(BRONZE, 1), run(IRON, 4));

        assertThat(RankBuffer.countdown(BRONZE, days)).isEqualTo(5);
        assertThat(RankBuffer.countdown(IRON, days)).isZero();
        assertThat(RankBuffer.countdown(SILVER, days)).isEqualTo(days.size());
        assertThat(RankBuffer.countdown(SILVER, List.of())).isZero();
    }

    @Test
    void atRiskNamesTheSoonestCountdown() {
        Day bronzeAndDiamondFailed = day("MFMMMF");
        Day diamondFailed = day("MMMMMF");

        List<Day> bronzeAtThree =
                days(run(bronzeAndDiamondFailed, 3), run(diamondFailed, 7), run(DIAMOND, 5));
        assertThat(next(DIAMOND, bronzeAtThree)).contains(DIAMOND);
        assertThat(atRisk(DIAMOND, bronzeAtThree)).contains(new AtRisk(DIAMOND, DIAMOND, 4));

        List<Day> bronzeAtTwelve =
                days(run(bronzeAndDiamondFailed, 10), run(day("MFMMMM"), 2), run(DIAMOND, 5));
        assertThat(next(DIAMOND, bronzeAtTwelve)).contains(DIAMOND);
        assertThat(atRisk(DIAMOND, bronzeAtTwelve)).contains(new AtRisk(DIAMOND, BRONZE, 2));
    }

    @Test
    void aTieGoesToTheLowestRank() {
        // Gold, Platinum, and Diamond all failed for two days: Gold is where the problem starts.
        List<Day> days = days(run(SILVER, 2), run(DIAMOND, 5));

        assertThat(atRisk(DIAMOND, days)).contains(new AtRisk(DIAMOND, GOLD, 12));
    }

    @Test
    void nothingIsAtRiskWhenEveryHeldRuleIsMet() {
        assertThat(atRisk(GOLD, days(run(day("MMMMFFFF"), 1), run(BRONZE, 20)))).isEmpty();
        assertThat(atRisk(NOTHING, run(day("F"), 3))).isEmpty();
        assertThat(atRisk(GOLD, List.of())).isEmpty();
    }

    // graceDays can be lowered in data before the next daily run. A rule already past its grace is
    // being lost, not at risk, and never shows zero or negative days.
    @Test
    void aRuleAlreadyPastItsLoweredGraceIsNotTheCause() {
        RankRules lowered = TestRankRules.withGrace(BRONZE, 3);
        // Bronze has been unmet 5 days (past its 3); Silver 5 days of its 14.
        List<Day> days = days(run(day("MFFMM"), 5), run(GOLD, 9));

        assertThat(RankBuffer.atRisk(Optional.of(GOLD), days, lowered))
                .contains(new AtRisk(GOLD, SILVER, 9));
        // With only the past-grace rule counting down there is nothing to warn about.
        List<Day> onlyBronze = days(run(day("MFMMM"), 5), run(GOLD, 9));
        assertThat(RankBuffer.atRisk(Optional.of(GOLD), onlyBronze, lowered)).isEmpty();
    }

    @Test
    void aRuleAboveTheHeldRankIsNeverAtRisk() {
        assertThat(atRisk(SILVER, days(run(day("MMMF"), 10), run(PLATINUM, 1)))).isEmpty();
    }

    private static Day evaluated(RankFactsBuilder person) {
        RankResult result = RankEvaluator.evaluate(person.build(), RULES);
        return RankBuffer.Day.of(result);
    }
}
