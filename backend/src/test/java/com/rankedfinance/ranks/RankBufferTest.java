package com.rankedfinance.ranks;

import static com.rankedfinance.ranks.Rank.BRONZE;
import static com.rankedfinance.ranks.Rank.DIAMOND;
import static com.rankedfinance.ranks.Rank.GOLD;
import static com.rankedfinance.ranks.Rank.IRON;
import static com.rankedfinance.ranks.Rank.LEGEND;
import static com.rankedfinance.ranks.Rank.PLATINUM;
import static com.rankedfinance.ranks.Rank.SILVER;
import static org.assertj.core.api.Assertions.assertThat;

import com.rankedfinance.ranks.RankBuffer.AtRisk;
import com.rankedfinance.ranks.RankBuffer.Day;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/**
 * The 14-day earn and drop rule, on the shipped day counts (earn 14 everywhere; drop 14 everywhere
 * except Silver, which drops at once). Day lists read newest first: {@code days(run(GOLD, 13),
 * run(SILVER, 1))} is thirteen Gold days after one Silver day.
 */
class RankBufferTest {

    private static final RankRules RULES = TestRankRules.shipped();
    private static final Rank NOTHING = null;

    @Test
    void theFirstRankIsInstant() {
        assertThat(next(NOTHING, days(run(GOLD, 1)))).contains(GOLD);
        assertThat(next(NOTHING, days(run(LEGEND, 1), run(IRON, 5)))).contains(LEGEND);
    }

    @Test
    void theFirstRankIsNoRankWhenTodayQualifiesForNothing() {
        assertThat(next(NOTHING, days(run(NOTHING, 1)))).isEmpty();
        assertThat(next(NOTHING, days(run(NOTHING, 1), run(GOLD, 20)))).isEmpty();
    }

    @Test
    void noStoredDaysLeavesTheRankAsItIs() {
        assertThat(next(GOLD, List.of())).contains(GOLD);
        assertThat(next(NOTHING, List.of())).isEmpty();
    }

    @Test
    void thirteenDaysAtGoldIsNotYetGold() {
        assertThat(next(SILVER, days(run(GOLD, 13), run(SILVER, 1)))).contains(SILVER);
    }

    @Test
    void fourteenDaysAtGoldEarnsGold() {
        assertThat(next(SILVER, days(run(GOLD, 14), run(SILVER, 1)))).contains(GOLD);
        assertThat(next(SILVER, days(run(GOLD, 14)))).contains(GOLD);
    }

    @Test
    void fifteenDaysAtGoldIsStillGold() {
        assertThat(next(SILVER, days(run(GOLD, 15), run(SILVER, 1)))).contains(GOLD);
    }

    @Test
    void oneDayBelowResetsTheClimb() {
        assertThat(next(SILVER, days(run(GOLD, 6), run(SILVER, 1), run(GOLD, 7)))).contains(SILVER);
        assertThat(next(SILVER, days(run(GOLD, 13), run(SILVER, 1), run(GOLD, 30))))
                .contains(SILVER);
        assertThat(next(SILVER, days(run(SILVER, 1), run(GOLD, 30)))).contains(SILVER);
    }

    @Test
    void youRiseToTheLowestRankOfTheWindow() {
        assertThat(next(SILVER, days(run(DIAMOND, 5), run(GOLD, 1), run(DIAMOND, 8))))
                .contains(GOLD);
    }

    @Test
    void aClimbCanSkipRanks() {
        assertThat(next(IRON, days(run(DIAMOND, 14)))).contains(DIAMOND);
    }

    @Test
    void thirteenDaysBelowKeepsTheRank() {
        assertThat(next(DIAMOND, days(run(PLATINUM, 13), run(DIAMOND, 1)))).contains(DIAMOND);
        assertThat(next(DIAMOND, days(run(PLATINUM, 13)))).contains(DIAMOND);
    }

    @Test
    void fourteenDaysBelowDropsIt() {
        assertThat(next(DIAMOND, days(run(PLATINUM, 14), run(DIAMOND, 1)))).contains(PLATINUM);
        assertThat(next(DIAMOND, days(run(PLATINUM, 14)))).contains(PLATINUM);
    }

    @Test
    void fifteenDaysBelowIsStillDropped() {
        assertThat(next(DIAMOND, days(run(PLATINUM, 15), run(DIAMOND, 1)))).contains(PLATINUM);
    }

    @Test
    void youDropToTheHighestRankOfTheWindow() {
        assertThat(
                        next(
                                DIAMOND,
                                days(
                                        run(GOLD, 4),
                                        run(PLATINUM, 2),
                                        run(GOLD, 8),
                                        run(DIAMOND, 3))))
                .contains(PLATINUM);
    }

    @Test
    void fourteenDaysOfNothingLosesEveryRank() {
        assertThat(next(BRONZE, days(run(NOTHING, 13), run(BRONZE, 1)))).contains(BRONZE);
        assertThat(next(BRONZE, days(run(NOTHING, 14), run(BRONZE, 1)))).isEmpty();
        assertThat(next(IRON, days(run(NOTHING, 14)))).isEmpty();
    }

    @Test
    void highInterestDebtDropsSilverAtOnce() {
        assertThat(next(GOLD, days(run(BRONZE, 1), run(GOLD, 30)))).contains(BRONZE);
        assertThat(next(GOLD, days(run(BRONZE, 1)))).contains(BRONZE);
        assertThat(next(SILVER, days(run(BRONZE, 1), run(SILVER, 30)))).contains(BRONZE);
    }

    @Test
    void droppingSilverAtOnceStillKeepsTheRanksBelowIt() {
        // Today qualifies for nothing: Silver goes now, Iron and Bronze have 14 days.
        assertThat(next(GOLD, days(run(NOTHING, 1), run(GOLD, 30)))).contains(BRONZE);
    }

    @Test
    void silverIsEarnedBackAfterFourteenCleanDays() {
        assertThat(next(BRONZE, days(run(SILVER, 13), run(BRONZE, 1), run(GOLD, 30))))
                .contains(BRONZE);
        assertThat(next(BRONZE, days(run(SILVER, 14), run(BRONZE, 1), run(GOLD, 30))))
                .contains(SILVER);
        assertThat(next(BRONZE, days(run(GOLD, 14), run(BRONZE, 1), run(GOLD, 30)))).contains(GOLD);
    }

    @Test
    void aDayAboveStopsTheDrop() {
        assertThat(next(GOLD, days(run(SILVER, 13), run(GOLD, 1), run(SILVER, 13)))).contains(GOLD);
        assertThat(next(GOLD, days(run(SILVER, 6), run(DIAMOND, 1), run(SILVER, 7))))
                .contains(GOLD);
    }

    @Test
    void fewerStoredDaysThanTheBufferNeverEarns() {
        assertThat(next(IRON, days(run(LEGEND, 13)))).contains(IRON);
        assertThat(next(IRON, days(run(LEGEND, 1)))).contains(IRON);
    }

    @Test
    void fewerStoredDaysThanTheBufferNeverDropsExceptAtOnce() {
        assertThat(next(BRONZE, days(run(NOTHING, 13)))).contains(BRONZE);
        assertThat(next(LEGEND, days(run(GOLD, 13)))).contains(LEGEND);
    }

    @Test
    void theDayCountsComeFromTheRules() {
        // Earn in 3 days, drop in 5, and Gold (not Silver) is the rank that drops at once.
        RankRules rules = TestRankRules.withDays(rank -> 3, rank -> rank == GOLD ? 0 : 5);

        assertThat(RankBuffer.next(Optional.of(SILVER), days(run(GOLD, 2)), rules))
                .contains(SILVER);
        assertThat(RankBuffer.next(Optional.of(SILVER), days(run(GOLD, 3)), rules)).contains(GOLD);
        assertThat(RankBuffer.next(Optional.of(DIAMOND), days(run(PLATINUM, 4)), rules))
                .contains(DIAMOND);
        assertThat(RankBuffer.next(Optional.of(DIAMOND), days(run(PLATINUM, 5)), rules))
                .contains(PLATINUM);
        assertThat(RankBuffer.next(Optional.of(DIAMOND), days(run(BRONZE, 1)), rules))
                .contains(SILVER);
        assertThat(RankBuffer.next(Optional.of(DIAMOND), days(run(IRON, 1)), rules))
                .contains(SILVER);
        assertThat(RankBuffer.atRisk(Optional.of(DIAMOND), days(run(PLATINUM, 2)), rules))
                .contains(new AtRisk(DIAMOND, 2, 3));
    }

    @Test
    void atRiskCountsDaysLeft() {
        assertThat(atRisk(DIAMOND, days(run(PLATINUM, 3), run(DIAMOND, 30))))
                .contains(new AtRisk(DIAMOND, 3, 11));
        assertThat(atRisk(DIAMOND, days(run(PLATINUM, 1)))).contains(new AtRisk(DIAMOND, 1, 13));
        assertThat(atRisk(DIAMOND, days(run(PLATINUM, 13), run(DIAMOND, 1))))
                .contains(new AtRisk(DIAMOND, 13, 1));
    }

    @Test
    void atRiskCountsOnlyTheNewestRunOfDaysBelow() {
        assertThat(atRisk(DIAMOND, days(run(PLATINUM, 2), run(DIAMOND, 1), run(PLATINUM, 9))))
                .contains(new AtRisk(DIAMOND, 2, 12));
    }

    @Test
    void atRiskNamesTheHighestRankInDanger() {
        // Three days at Gold put both Diamond and Platinum in danger; Diamond is the one to show.
        assertThat(atRisk(DIAMOND, days(run(GOLD, 3), run(PLATINUM, 4), run(DIAMOND, 30))))
                .contains(new AtRisk(DIAMOND, 7, 7));
    }

    @Test
    void atRiskFallsToALowerRankOnceTheHigherOneIsPastSaving() {
        // Diamond's 14 days are up (the caller will drop it); Platinum has had 3 days below.
        assertThat(atRisk(DIAMOND, days(run(GOLD, 3), run(PLATINUM, 11))))
                .contains(new AtRisk(PLATINUM, 3, 11));
    }

    @Test
    void aRankThatDropsAtOnceIsNeverAtRisk() {
        assertThat(atRisk(SILVER, days(run(BRONZE, 1), run(SILVER, 30)))).isEmpty();
        assertThat(atRisk(SILVER, days(run(IRON, 2), run(SILVER, 30))))
                .contains(new AtRisk(BRONZE, 2, 12));
    }

    // ---- Days in grace: a rank missed only for something not yet known ---------------------

    @Test
    void daysInGraceKeepARankThatOtherwiseDropsAtOnce() {
        assertThat(next(SILVER, days(grace(BRONZE, 1), run(SILVER, 30)))).contains(SILVER);
        assertThat(next(SILVER, days(grace(BRONZE, 13), run(SILVER, 30)))).contains(SILVER);
        assertThat(next(GOLD, days(grace(BRONZE, 13), run(GOLD, 30)))).contains(GOLD);
    }

    @Test
    void graceRunsOutAfterItsDays() {
        assertThat(next(SILVER, days(grace(BRONZE, 14), run(SILVER, 30)))).contains(BRONZE);
        assertThat(next(SILVER, days(grace(BRONZE, 15), run(SILVER, 30)))).contains(BRONZE);
        // Gold goes with it: its own 14 days below are up on the same day.
        assertThat(next(GOLD, days(grace(BRONZE, 14), run(GOLD, 30)))).contains(BRONZE);
    }

    @Test
    void anOrdinaryDayBelowEndsTheGraceAtOnce() {
        // Thirteen days in grace, then today the debt turns out to be high-interest.
        assertThat(next(SILVER, days(run(BRONZE, 1), grace(BRONZE, 5), run(SILVER, 30))))
                .contains(BRONZE);
        // Today is in grace, but the day before was not: nothing brings the rank back.
        assertThat(next(SILVER, days(grace(BRONZE, 1), run(BRONZE, 1), run(SILVER, 30))))
                .contains(BRONZE);
    }

    @Test
    void aDayThatQualifiesEndsTheGraceRun() {
        assertThat(next(SILVER, days(grace(BRONZE, 13), run(SILVER, 1), grace(BRONZE, 13))))
                .contains(SILVER);
    }

    @Test
    void graceCoversOnlyItsOwnRank() {
        // Bronze itself isn't met, so the day is plainly below Silver: it drops at once, as ever.
        assertThat(next(SILVER, days(run(IRON, 1), grace(BRONZE, 5), run(SILVER, 30))))
                .contains(BRONZE);
        // Diamond is below its line in the ordinary way while Silver is in grace.
        assertThat(next(DIAMOND, days(grace(BRONZE, 13), run(DIAMOND, 30)))).contains(DIAMOND);
        assertThat(next(DIAMOND, days(grace(BRONZE, 14), run(DIAMOND, 30)))).contains(BRONZE);
    }

    @Test
    void aDayInGraceNeverEarns() {
        assertThat(next(BRONZE, days(grace(BRONZE, 30)))).contains(BRONZE);
        assertThat(next(BRONZE, days(run(SILVER, 13), grace(BRONZE, 1), run(SILVER, 30))))
                .contains(BRONZE);
        // The very first rank is what the day qualifies for, not the rank in grace.
        assertThat(next(NOTHING, days(grace(BRONZE, 1)))).contains(BRONZE);
    }

    @Test
    void aRankInGraceIsAtRiskWithItsGraceDaysLeft() {
        assertThat(atRisk(SILVER, days(grace(BRONZE, 1), run(SILVER, 30))))
                .contains(new AtRisk(SILVER, 1, 13));
        assertThat(atRisk(SILVER, days(grace(BRONZE, 13), run(SILVER, 30))))
                .contains(new AtRisk(SILVER, 13, 1));
        // The highest rank in danger is the one shown.
        assertThat(atRisk(GOLD, days(grace(BRONZE, 3), run(GOLD, 30))))
                .contains(new AtRisk(GOLD, 3, 11));
        assertThat(atRisk(SILVER, days(grace(BRONZE, 14), run(SILVER, 30)))).isEmpty();
    }

    @Test
    void theGraceDaysComeFromTheRules() {
        RankRules rules = TestRankRules.withDays(rank -> 14, rank -> rank == SILVER ? 0 : 14, 3);

        assertThat(RankBuffer.next(Optional.of(SILVER), days(grace(BRONZE, 2)), rules))
                .contains(SILVER);
        assertThat(RankBuffer.next(Optional.of(SILVER), days(grace(BRONZE, 3)), rules))
                .contains(BRONZE);
        assertThat(RankBuffer.atRisk(Optional.of(SILVER), days(grace(BRONZE, 2)), rules))
                .contains(new AtRisk(SILVER, 2, 1));
    }

    @Test
    void noRiskWhenTodayQualifies() {
        assertThat(atRisk(DIAMOND, days(run(DIAMOND, 1), run(PLATINUM, 13)))).isEmpty();
        assertThat(atRisk(DIAMOND, days(run(LEGEND, 1)))).isEmpty();
    }

    @Test
    void noRiskWithNoRankOrNoDays() {
        assertThat(atRisk(NOTHING, days(run(NOTHING, 3)))).isEmpty();
        assertThat(atRisk(DIAMOND, List.of())).isEmpty();
    }

    @Test
    void noRiskOnceEveryDropHasRunOut() {
        assertThat(atRisk(IRON, days(run(NOTHING, 14)))).isEmpty();
    }

    private static Optional<Rank> next(Rank held, List<Day> days) {
        return RankBuffer.next(Optional.ofNullable(held), days, RULES);
    }

    private static Optional<AtRisk> atRisk(Rank held, List<Day> days) {
        return RankBuffer.atRisk(Optional.ofNullable(held), days, RULES);
    }

    /**
     * {@code count} days in a row at one qualifying rank; {@code NOTHING} is a day with no rank.
     */
    private static List<Day> run(Rank rank, int count) {
        return Collections.nCopies(count, Day.of(Optional.ofNullable(rank)));
    }

    /** {@code count} days at one rank that miss the rank just above only for something unknown. */
    private static List<Day> grace(Rank rank, int count) {
        Rank above = Rank.values()[rank.ordinal() + 1];
        return Collections.nCopies(count, new Day(Optional.of(rank), Optional.of(above)));
    }

    /** Runs joined newest first, the order the buffer reads them in. */
    @SafeVarargs
    private static List<Day> days(List<Day>... runs) {
        List<Day> days = new ArrayList<>();
        for (List<Day> run : runs) {
            days.addAll(run);
        }
        return days;
    }
}
