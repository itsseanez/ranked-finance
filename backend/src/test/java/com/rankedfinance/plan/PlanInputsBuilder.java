package com.rankedfinance.plan;

import com.rankedfinance.ranks.Rank;
import com.rankedfinance.ranks.RankBuffer;
import com.rankedfinance.ranks.RankEvaluator;
import com.rankedfinance.ranks.RankFacts;
import com.rankedfinance.ranks.RankFactsBuilder;
import com.rankedfinance.ranks.RankResult;
import com.rankedfinance.ranks.RankRules;
import com.rankedfinance.ranks.RankToday;
import com.rankedfinance.ranks.TestRankRules;
import com.rankedfinance.user.EstimateView;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Builds {@link PlanSteps#build}'s inputs for tests. The facts come from {@link RankFactsBuilder};
 * the held rank defaults to what the facts qualify for today, so a test sets it only to show a rank
 * at risk or dropped.
 */
final class PlanInputsBuilder {
    static final LocalDate TODAY = LocalDate.of(2026, 12, 11);

    private final RankFacts facts;
    private Optional<Rank> held;
    private Optional<RankBuffer.AtRisk> atRisk = Optional.empty();
    private Optional<Rank> droppedFrom = Optional.empty();
    private final List<PlanGoal> goals = new ArrayList<>();
    private final Map<UUID, BigDecimal> goalBalances = new HashMap<>();
    private PayoffOrder order = PayoffOrder.HIGHEST_APR;
    private final Map<UUID, LoanRoute> routes = new HashMap<>();

    private PlanInputsBuilder(RankFacts facts) {
        this.facts = facts;
        this.held = RankEvaluator.evaluate(facts, rules()).qualifying();
    }

    static PlanInputsBuilder planFor(RankFactsBuilder facts) {
        return new PlanInputsBuilder(facts.build());
    }

    static PlanInputsBuilder planFor(RankFacts facts) {
        return new PlanInputsBuilder(facts);
    }

    PlanInputsBuilder held(Rank rank) {
        this.held = Optional.of(rank);
        return this;
    }

    /** The held rank is at risk because {@code cause}'s rule is counting down. */
    PlanInputsBuilder atRisk(Rank cause, int daysLeft) {
        this.atRisk = Optional.of(new RankBuffer.AtRisk(held.orElseThrow(), cause, daysLeft));
        return this;
    }

    PlanInputsBuilder droppedFrom(Rank rank) {
        this.droppedFrom = Optional.of(rank);
        return this;
    }

    /** A goal with a random id, placed last in its gap. */
    PlanInputsBuilder goal(String name, String amount, Rank afterRank) {
        int position = (int) goals.stream().filter(g -> g.afterRank() == afterRank).count();
        return goal(
                new PlanGoal(UUID.randomUUID(), name, d(amount), null, null, afterRank, position));
    }

    PlanInputsBuilder goal(PlanGoal goal) {
        goals.add(goal);
        return this;
    }

    PlanInputsBuilder goalBalance(UUID accountId, String balance) {
        goalBalances.put(accountId, d(balance));
        return this;
    }

    PlanInputsBuilder order(PayoffOrder order) {
        this.order = order;
        return this;
    }

    PlanInputsBuilder route(UUID loanId, LoanRoute route) {
        routes.put(loanId, route);
        return this;
    }

    List<PlanGoal> goals() {
        return goals;
    }

    RankToday today() {
        RankRules rules = rules();
        RankResult result = RankEvaluator.evaluate(facts, rules);
        return new RankToday(
                TODAY,
                facts,
                result,
                rules,
                held,
                atRisk,
                droppedFrom,
                "USD",
                RankToday.Flows.none(),
                EstimateView.STANDARD);
    }

    PlanLayout build() {
        return PlanSteps.build(today(), goals, goalBalances, order, routes);
    }

    private static RankRules rules() {
        return TestRankRules.shipped();
    }

    private static BigDecimal d(String value) {
        return new BigDecimal(value);
    }
}
