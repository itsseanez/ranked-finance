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

    @Test
    void aSpendingMultipleBelowOneFailsToLoad() {
        assertThatThrownBy(() -> TestRankRules.withSpendingMultiple(Rank.DIAMOND, 0))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("The rank definitions are incomplete.");
    }

    @Test
    void multiplesMustRiseFromDiamondToLegend() {
        // Shipped: 1, 3, 10, 25. Master at 1 equals Diamond; Master at 20 passes Grandmaster.
        assertThatThrownBy(() -> TestRankRules.withSpendingMultiple(Rank.MASTER, 1))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("The rank definitions are incomplete.");
        assertThatThrownBy(() -> TestRankRules.withSpendingMultiple(Rank.MASTER, 20))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("The rank definitions are incomplete.");
    }

    @Test
    void theShippedMultiplesLoad() {
        RankRules shipped = TestRankRules.shipped();
        assertThat(shipped.spendingMultiple(Rank.DIAMOND)).isEqualTo(1);
        assertThat(shipped.spendingMultiple(Rank.MASTER)).isEqualTo(3);
        assertThat(shipped.spendingMultiple(Rank.GRANDMASTER)).isEqualTo(10);
        assertThat(shipped.spendingMultiple(Rank.LEGEND)).isEqualTo(25);
    }

    @Test
    void aRankNotScaledToSpendingHasNoMultiple() {
        assertThatThrownBy(() -> TestRankRules.shipped().spendingMultiple(Rank.GOLD))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("GOLD");
    }

    @Test
    void theShippedGrowthIsSevenPercent() {
        assertThat(TestRankRules.shipped().annualGrowth()).isEqualByComparingTo("0.07");
    }

    /** ranks.json without Legend's growth must stop startup, not fall back to a number in code. */
    @Test
    void aMissingGrowthFailsLoudly() {
        assertThatThrownBy(() -> TestRankRules.withParam(Rank.LEGEND, "growth", null))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("The rank definitions are incomplete.");
    }

    /** A date that assumes no growth, or a loss, isn't the estimate the page names. */
    @Test
    void aGrowthThatIsNotPositiveFailsLoudly() {
        for (String rate : new String[] {"0", "-0.05", "-1", "-1.5"}) {
            assertThatThrownBy(() -> TestRankRules.withParam(Rank.LEGEND, "growth", rate))
                    .as(rate)
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessage("The rank definitions are incomplete.");
        }
    }

    @Test
    void theShippedPreTaxDiscountLoads() {
        assertThat(TestRankRules.shipped().preTaxDiscount()).isEqualByComparingTo("0.15");
    }

    @Test
    void aPreTaxDiscountOutsideZeroToOneFailsToLoad() {
        for (String discount : new String[] {"1.0", "1", "-0.1", "abc"}) {
            assertThatThrownBy(
                            () -> TestRankRules.withParam(Rank.LEGEND, "preTaxDiscount", discount))
                    .as(discount)
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessage("The rank definitions are incomplete.");
        }
        assertThat(TestRankRules.withParam(Rank.LEGEND, "preTaxDiscount", "0").preTaxDiscount())
                .isEqualByComparingTo("0");
    }

    @Test
    void aMissingPreTaxDiscountFailsToLoad() {
        assertThatThrownBy(() -> TestRankRules.withParam(Rank.LEGEND, "preTaxDiscount", null))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("The rank definitions are incomplete.");
    }

    // 14 days of grace (30 for Legend), each paused by up to 13 met days, can reach 30 x 14 back.
    @Test
    void theLookbackIsTheLongestGraceTimesTheLongestClear() {
        assertThat(TestRankRules.shipped().lookbackDays()).isEqualTo(420);
        assertThat(TestRankRules.withClearDays(Rank.GOLD, 20).lookbackDays()).isEqualTo(600);
    }

    @Test
    void clearDaysBelowOneFailToLoad() {
        assertThatThrownBy(() -> TestRankRules.withClearDays(Rank.GOLD, 0))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("The rank definitions are incomplete.");
        assertThat(TestRankRules.withClearDays(Rank.GOLD, 1).clearDays(Rank.GOLD)).isEqualTo(1);
    }
}
