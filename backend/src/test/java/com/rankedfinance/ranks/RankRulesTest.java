package com.rankedfinance.ranks;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

/** The rules as data: what loads and what fails to. Plain JUnit, no database. */
class RankRulesTest {

    /** Diamond to Legend share one averaging window, so their averages read the same days. */
    @Test
    void rollingWindowsMustMatch() {
        // Shipped: Diamond averages over 30 days. Legend over 60 doesn't match.
        assertThatThrownBy(
                        () -> TestRankRules.withMeasure(Rank.LEGEND, Measure.ROLLING_AVERAGE, 60))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("The rank definitions are incomplete.");

        // Shipped: all of them on 30.
        RankRules shipped = TestRankRules.shipped();
        for (Rank rank : new Rank[] {Rank.DIAMOND, Rank.MASTER, Rank.GRANDMASTER, Rank.LEGEND}) {
            assertThat(shipped.measure(rank)).as("%s", rank).isEqualTo(Measure.ROLLING_AVERAGE);
            assertThat(shipped.windowDays(rank)).as("%s", rank).isEqualTo(30);
        }

        // A rank on today's value has no window to match.
        RankRules diamondCurrent = TestRankRules.withMeasure(Rank.DIAMOND, Measure.CURRENT, null);
        assertThat(diamondCurrent.measure(Rank.DIAMOND)).isEqualTo(Measure.CURRENT);
    }
}
