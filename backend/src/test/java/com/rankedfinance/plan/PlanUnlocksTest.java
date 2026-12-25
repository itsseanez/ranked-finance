package com.rankedfinance.plan;

import static com.rankedfinance.accounts.DebtType.AUTO;
import static com.rankedfinance.accounts.DebtType.STUDENT;
import static com.rankedfinance.plan.PlanInputsBuilder.planFor;
import static org.assertj.core.api.Assertions.assertThat;

import com.rankedfinance.ranks.Projection;
import com.rankedfinance.ranks.ProjectionOutcome;
import com.rankedfinance.ranks.Rank;
import com.rankedfinance.ranks.RankFacts;
import com.rankedfinance.ranks.RankFactsBuilder;
import java.util.EnumMap;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** Diamond's own number is met, but it waits on Gold's fund (9,000.00) and a low-rate loan. */
class PlanUnlocksTest {

    @Test
    void payingTheLoanOffKeepsPlatinumAsTheRankToWaitFor() {
        RankFacts facts = shortFund().debt(AUTO, "6000.00", "4.900").build();

        assertThat(diamondUnlocksWith(planFor(facts))).isEqualTo(Rank.PLATINUM);
        assertThat(diamondUnlocksWith(planFor(facts).route(loan(facts, 0), LoanRoute.PAY_OFF)))
                .isEqualTo(Rank.PLATINUM);
    }

    @Test
    void buildingTheCoverMakesItPartOfGoldsFund() {
        RankFacts facts = shortFund().debt(AUTO, "6000.00", "4.900").build();

        assertThat(diamondUnlocksWith(planFor(facts).route(loan(facts, 0), LoanRoute.BUILD_COVER)))
                .isEqualTo(Rank.GOLD);
    }

    @Test
    void oneLoanToPayOffIsEnoughToWaitForPlatinum() {
        RankFacts facts =
                shortFund()
                        .debt(AUTO, "6000.00", "4.900")
                        .debt(STUDENT, "2000.00", "4.000")
                        .build();

        assertThat(diamondUnlocksWith(planFor(facts).route(loan(facts, 0), LoanRoute.BUILD_COVER)))
                .isEqualTo(Rank.PLATINUM);
    }

    // With Gold met there is no Gold step left to wait for: the cover is all that's missing.
    @Test
    void onceGoldIsMetTheCoverIsPlatinums() {
        RankFacts facts =
                shortFund().emergencyFund("9000.00").debt(AUTO, "6000.00", "4.900").build();

        assertThat(diamondUnlocksWith(planFor(facts).route(loan(facts, 0), LoanRoute.BUILD_COVER)))
                .isEqualTo(Rank.PLATINUM);
    }

    private static RankFactsBuilder shortFund() {
        return RankFactsBuilder.aGoldPerson().emergencyFund("1000.00");
    }

    private static UUID loan(RankFacts facts, int index) {
        return facts.debts().get(index).id();
    }

    private static Rank diamondUnlocksWith(PlanInputsBuilder plan) {
        Map<Rank, Projection> dates = new EnumMap<>(Rank.class);
        for (Rank rank : Rank.values()) {
            dates.put(rank, new Projection(ProjectionOutcome.UNKNOWN, null));
        }
        dates.put(Rank.DIAMOND, new Projection(ProjectionOutcome.UNKNOWN, null, Rank.PLATINUM));
        Map<Rank, Projection> named = PlanUnlocks.name(dates, plan.today(), plan.build());
        assertThat(named.get(Rank.GOLD)).isEqualTo(dates.get(Rank.GOLD));
        return named.get(Rank.DIAMOND).unlocksWith();
    }
}
