package com.rankedfinance.ranks;

import static com.rankedfinance.accounts.DebtType.AUTO;
import static com.rankedfinance.accounts.DebtType.CARD;
import static com.rankedfinance.ranks.RankFactsBuilder.aGoldPerson;
import static com.rankedfinance.ranks.RankFactsBuilder.aSilverPerson;
import static org.assertj.core.api.Assertions.assertThat;

import com.rankedfinance.ranks.RankBuffer.AtRisk;
import com.rankedfinance.ranks.RankBuffer.Day;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/**
 * Debts and the emergency fund, day by day through both pure classes: each day's facts go through
 * {@link RankEvaluator}, and the days so far through {@link RankBuffer}, the way the daily job does
 * it. Nothing costs a rank at once any more: a debt known to be over the APR limit fails Silver, a
 * debt with no APR leaves it unverified, and either way the rank gets its full grace days (14 as
 * shipped) with an at-risk warning from the first day.
 */
class HighInterestDebtTest {

    private static final RankRules RULES = TestRankRules.shipped();

    /** One person's days: the rank held, and the evaluated days newest first. */
    private static final class Days {
        private final List<Day> stored = new ArrayList<>();
        private Optional<Rank> held = Optional.empty();

        /** {@code count} more days with these facts; the first one ever sets the rank at once. */
        Days live(int count, RankFactsBuilder person) {
            for (int i = 0; i < count; i++) {
                stored.addFirst(Day.of(RankEvaluator.evaluate(person.build(), RULES)));
                held = RankBuffer.next(held, stored, RULES, RankBuffer.allDays(stored));
            }
            return this;
        }

        Optional<Rank> held() {
            return held;
        }

        Optional<AtRisk> atRisk() {
            return RankBuffer.atRisk(held, stored, RULES, RankBuffer.allDays(stored));
        }
    }

    /** Gold, with a 6% loan in Platinum's way so Platinum stays out of reach. */
    private static RankFactsBuilder goldOnly() {
        return aGoldPerson().debt(AUTO, "4000.00", "6.000");
    }

    private static Days aGoldHolder() {
        Days days = new Days().live(20, goldOnly());
        assertThat(days.held()).contains(Rank.GOLD);
        return days;
    }

    private static Days aSilverHolder() {
        Days days = new Days().live(20, aSilverPerson());
        assertThat(days.held()).contains(Rank.SILVER);
        return days;
    }

    private static RankFactsBuilder withALoanAt(String apr) {
        return aSilverPerson().debt(AUTO, "9000.00", apr);
    }

    private static RankFactsBuilder withALoanWithNoApr() {
        return aSilverPerson().debtWithNoApr(AUTO, "9000.00");
    }

    // ---- A lower rank slipping --------------------------------------------------------------

    @Test
    void theEmergencyFundUnderBronzesLineForOneDayKeepsGold() {
        Days days = aGoldHolder().live(1, goldOnly().emergencyFund("900.00"));

        assertThat(days.held()).contains(Rank.GOLD);
        assertThat(days.atRisk()).contains(new AtRisk(Rank.GOLD, Rank.BRONZE, 13));
    }

    @Test
    void theEmergencyFundUnderBronzesLineForFourteenDaysDrops() {
        Days days = aGoldHolder();

        for (int day = 1; day <= 13; day++) {
            days.live(1, goldOnly().emergencyFund("900.00"));
            assertThat(days.held()).as("day %d", day).contains(Rank.GOLD);
            assertThat(days.atRisk())
                    .as("day %d", day)
                    .contains(new AtRisk(Rank.GOLD, Rank.BRONZE, 14 - day));
        }
        days.live(1, goldOnly().emergencyFund("900.00"));

        assertThat(days.held()).contains(Rank.IRON);
    }

    @Test
    void aRefillInsideTheGraceClearsTheRisk() {
        Days days = aGoldHolder().live(5, goldOnly().emergencyFund("900.00"));

        days.live(1, goldOnly());

        assertThat(days.held()).contains(Rank.GOLD);
        assertThat(days.atRisk()).isEmpty();
    }

    // ---- Known high-interest debt: the full grace -------------------------------------------

    @Test
    void aKnownHighRateCardPutsGoldAtRiskOnSilver() {
        Days days = aGoldHolder().live(1, goldOnly().debt(CARD, "500.00", "24.000"));

        assertThat(days.held()).contains(Rank.GOLD);
        assertThat(days.atRisk()).contains(new AtRisk(Rank.GOLD, Rank.SILVER, 13));
    }

    @Test
    void aKnownHighRateCardDropsSilverAfterFourteenDays() {
        Days days = aSilverHolder();

        for (int day = 1; day <= 13; day++) {
            days.live(1, aSilverPerson().debt(CARD, "500.00", "24.000"));
            assertThat(days.held()).as("day %d", day).contains(Rank.SILVER);
            assertThat(days.atRisk())
                    .as("day %d", day)
                    .contains(new AtRisk(Rank.SILVER, Rank.SILVER, 14 - day));
        }
        days.live(1, aSilverPerson().debt(CARD, "500.00", "24.000"));

        assertThat(days.held()).contains(Rank.BRONZE);
        assertThat(days.atRisk()).isEmpty();
    }

    @Test
    void theSoonerCountdownIsTheOneShown() {
        // The fund dipped first; the card came three days later. Bronze runs out first.
        Days days = aGoldHolder().live(3, goldOnly().emergencyFund("900.00"));
        RankFactsBuilder both = goldOnly().emergencyFund("900.00").debt(CARD, "500.00", "24.000");
        days.live(1, both);

        assertThat(days.held()).contains(Rank.GOLD);
        assertThat(days.atRisk()).contains(new AtRisk(Rank.GOLD, Rank.BRONZE, 10));
    }

    @Test
    void silverIsEarnedBackTheDayTheCardIsPaidOff() {
        Days days = aSilverHolder().live(20, aSilverPerson().debt(CARD, "500.00", "24.000"));
        assertThat(days.held()).contains(Rank.BRONZE);

        days.live(1, aSilverPerson()); // paid off

        assertThat(days.held()).contains(Rank.SILVER);
        assertThat(days.atRisk()).isEmpty();
    }

    // ---- A debt with no APR: unverified, which counts the same --------------------------------

    @Test
    void aLoanWithNoAprKeepsSilverForThirteenDaysAndLosesItOnTheFourteenth() {
        Days days = aSilverHolder();

        for (int day = 1; day <= 13; day++) {
            days.live(1, withALoanWithNoApr());
            assertThat(days.held()).as("day %d", day).contains(Rank.SILVER);
            assertThat(days.atRisk())
                    .as("day %d", day)
                    .contains(new AtRisk(Rank.SILVER, Rank.SILVER, 14 - day));
        }
        days.live(1, withALoanWithNoApr());

        assertThat(days.held()).contains(Rank.BRONZE);
        assertThat(days.atRisk()).isEmpty();
    }

    @Test
    void anAprEnteredUnderTheLimitKeepsSilverWithNoRisk() {
        Days days = aSilverHolder().live(4, withALoanWithNoApr());
        assertThat(days.atRisk()).contains(new AtRisk(Rank.SILVER, Rank.SILVER, 10));

        days.live(1, withALoanAt("4.000")); // entered on day 5

        assertThat(days.held()).contains(Rank.SILVER);
        assertThat(days.atRisk()).isEmpty();
        assertThat(days.live(30, withALoanAt("4.000")).held()).contains(Rank.SILVER);
    }

    @Test
    void anAprEnteredOverTheLimitKeepsCountingFromTheFirstDay() {
        Days days = aSilverHolder().live(4, withALoanWithNoApr());

        days.live(1, withALoanAt("12.000")); // entered on day 5: failed instead of unverified

        assertThat(days.held()).contains(Rank.SILVER);
        assertThat(days.atRisk()).contains(new AtRisk(Rank.SILVER, Rank.SILVER, 9));
        assertThat(days.live(9, withALoanAt("12.000")).held()).contains(Rank.BRONZE);
    }

    @Test
    void silverIsNotEarnedWhileAnAprIsMissing() {
        // The first rank is whatever the day meets, and an unverified Silver isn't met.
        Days days = new Days().live(1, withALoanWithNoApr());
        assertThat(days.held()).contains(Rank.BRONZE);

        days.live(60, withALoanWithNoApr());
        assertThat(days.held()).contains(Rank.BRONZE);
        assertThat(days.atRisk()).isEmpty();

        // Once the rate is in, Silver is earned that day.
        assertThat(days.live(1, withALoanAt("4.000")).held()).contains(Rank.SILVER);
    }
}
