package com.rankedfinance.plan;

import com.rankedfinance.ranks.Projection;
import com.rankedfinance.ranks.Rank;
import com.rankedfinance.ranks.RankDates;
import com.rankedfinance.ranks.RankToday;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Component;

/** Gives the Ranks page the plan's dates, so one date per rank shows everywhere. */
@Component
class PlanRankDates implements RankDates {

    private final PlanService plan;

    PlanRankDates(PlanService plan) {
        this.plan = plan;
    }

    @Override
    public Optional<Map<Rank, Projection>> datesFor(UUID householdId, RankToday today) {
        return plan.dates(householdId, today);
    }
}
