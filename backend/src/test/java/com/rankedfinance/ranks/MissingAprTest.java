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
 * High-interest debt and a missing APR, day by day through both pure classes: each day's facts go
 * through {@link RankEvaluator}, and the days so far through {@link RankBuffer}, the way the daily
 * job does it. A known rate over the limit costs Silver at once; a debt with no APR gets the grace
 * days (14 as shipped) to have its rate entered.
 */
class MissingAprTest {

    private static final RankRules RULES = TestRankRules.shipped();

    /** One person's days: the rank held, and the stored days newest first. */
    private static final class Days {
        private final List<Day> stored = new ArrayList<>();
        private Optional<Rank> held = Optional.empty();

        /** {@code count} more days with these facts; the first one ever sets the rank at once. */
        Days live(int count, RankFactsBuilder person) {
            for (int i = 0; i < count; i++) {
                RankResult result = RankEvaluator.evaluate(person.build(), RULES);
                stored.addFirst(new Day(result.qualifying(), result.graceRank()));
                held = RankBuffer.next(held, stored, RULES);
            }
            return this;
        }

        Optional<Rank> held() {
            return held;
        }

        Optional<AtRisk> atRisk() {
            return RankBuffer.atRisk(held, stored, RULES);
        }
    }

    private static RankFactsBuilder withALoanAt(String apr) {
        return aSilverPerson().debt(AUTO, "9000.00", apr);
    }

    private static RankFactsBuilder withALoanWithNoApr() {
        return aSilverPerson().debtWithNoApr(AUTO, "9000.00");
    }

    @Test
    void aKnownHighRateCardDropsSilverToday() {
        Days days = new Days().live(20, aSilverPerson());
        assertThat(days.held()).contains(Rank.SILVER);

        days.live(1, aSilverPerson().debt(CARD, "500.00", "24.000"));

        assertThat(days.held()).contains(Rank.BRONZE);
        assertThat(days.atRisk()).isEmpty();
    }

    @Test
    void aLoanWithNoAprKeepsSilverForThirteenDaysAndLosesItOnTheFourteenth() {
        Days days = new Days().live(20, aSilverPerson());

        for (int day = 1; day <= 13; day++) {
            days.live(1, withALoanWithNoApr());
            assertThat(days.held()).as("day %d", day).contains(Rank.SILVER);
            assertThat(days.atRisk())
                    .as("day %d", day)
                    .contains(new AtRisk(Rank.SILVER, day, 14 - day));
        }
        days.live(1, withALoanWithNoApr());

        assertThat(days.held()).contains(Rank.BRONZE);
        assertThat(days.atRisk()).isEmpty();
    }

    @Test
    void anAprEnteredUnderTheLimitKeepsSilverWithNoRisk() {
        Days days = new Days().live(20, aSilverPerson()).live(4, withALoanWithNoApr());
        assertThat(days.atRisk()).contains(new AtRisk(Rank.SILVER, 4, 10));

        days.live(1, withALoanAt("4.000")); // entered on day 5

        assertThat(days.held()).contains(Rank.SILVER);
        assertThat(days.atRisk()).isEmpty();
        // And it stays kept: the four days without a rate are behind it.
        assertThat(days.live(30, withALoanAt("4.000")).held()).contains(Rank.SILVER);
    }

    @Test
    void anAprEnteredOverTheLimitDropsSilverThatDay() {
        Days days = new Days().live(20, aSilverPerson()).live(4, withALoanWithNoApr());
        assertThat(days.held()).contains(Rank.SILVER);

        days.live(1, withALoanAt("12.000")); // entered on day 5

        assertThat(days.held()).contains(Rank.BRONZE);
        assertThat(days.atRisk()).isEmpty();
    }

    @Test
    void silverIsNotEarnedWhileAnAprIsMissing() {
        // The first rank is whatever the day qualifies for, and a missing APR isn't Silver.
        Days days = new Days().live(1, withALoanWithNoApr());
        assertThat(days.held()).contains(Rank.BRONZE);

        days.live(60, withALoanWithNoApr());
        assertThat(days.held()).contains(Rank.BRONZE);
        assertThat(days.atRisk()).isEmpty();

        // Once the rate is in, Silver takes its 14 days like any rank.
        days.live(13, withALoanAt("4.000"));
        assertThat(days.held()).contains(Rank.BRONZE);
        assertThat(days.live(1, withALoanAt("4.000")).held()).contains(Rank.SILVER);
    }

    @Test
    void aHigherRankIsAtRiskForTheSameDaysAndGoesWithSilver() {
        Days days = new Days().live(20, aGoldPerson());
        assertThat(days.held()).contains(Rank.GOLD);

        days.live(13, aGoldPerson().debtWithNoApr(AUTO, "9000.00"));
        assertThat(days.held()).contains(Rank.GOLD);
        assertThat(days.atRisk()).contains(new AtRisk(Rank.GOLD, 13, 1));

        days.live(1, aGoldPerson().debtWithNoApr(AUTO, "9000.00"));
        assertThat(days.held()).contains(Rank.BRONZE);
    }

    @Test
    void aSecondDebtWithAKnownHighRateEndsTheGrace() {
        Days days = new Days().live(20, aSilverPerson()).live(3, withALoanWithNoApr());
        assertThat(days.held()).contains(Rank.SILVER);

        days.live(1, withALoanWithNoApr().debt(CARD, "500.00", "24.000"));

        assertThat(days.held()).contains(Rank.BRONZE);
    }
}
