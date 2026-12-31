package com.rankedfinance.plan;

import static com.rankedfinance.plan.PlanRoutes.fund;
import static com.rankedfinance.plan.PlanRoutes.gap;
import static com.rankedfinance.plan.PlanRoutes.goal;
import static com.rankedfinance.plan.PlanRoutes.layout;
import static com.rankedfinance.plan.PlanRoutes.metThrough;
import static com.rankedfinance.plan.PlanRoutes.pureCostChange;
import static com.rankedfinance.plan.PlanRoutes.section;
import static org.assertj.core.api.Assertions.assertThat;

import com.rankedfinance.ranks.Rank;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;

class PlanTargetsTest {

    private static final PlanStep DAYCARE =
            pureCostChange("Daycare", LocalDate.of(2027, 6, 1), "-900.00", false);

    @Test
    void anEventWithNothingToSaveIsNeverStepOne() {
        PlanStep trip = goal("trip", "500.00");
        PlanStep gold = fund(Rank.GOLD, "0.00", "9000.00");

        assertThat(
                        PlanTargets.of(
                                layout(gap(null, DAYCARE, trip), section(Rank.GOLD, gold)),
                                metThrough(Rank.SILVER)))
                .isEqualTo(new PlanTargets(trip, Rank.GOLD));
        assertThat(
                        PlanTargets.of(
                                layout(gap(null, DAYCARE), section(Rank.GOLD, gold)),
                                metThrough(Rank.SILVER)))
                .isEqualTo(new PlanTargets(gold, Rank.GOLD));
    }

    @Test
    void aRouteWithOnlySuchAnEventIsFinished() {
        assertThat(PlanTargets.of(layout(gap(null, DAYCARE)), metThrough(Rank.LEGEND)))
                .isEqualTo(new PlanTargets(null, null));
    }
}
