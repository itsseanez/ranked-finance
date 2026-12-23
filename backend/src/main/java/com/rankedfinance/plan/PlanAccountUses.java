package com.rankedfinance.plan;

import com.rankedfinance.accounts.AccountUses;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * The plan's hold on accounts (see AccountUses): a goal saving into an account, and a loan's payoff
 * route. Reads the household's goals and routes, a handful of rows each.
 */
@Component
class PlanAccountUses implements AccountUses {

    private final PlanRepository repository;

    PlanAccountUses(PlanRepository repository) {
        this.repository = repository;
    }

    @Override
    public List<String> holding(UUID householdId, UUID accountId) {
        List<String> holds = new ArrayList<>();
        for (PlanGoal goal : repository.goals(householdId)) {
            if (accountId.equals(goal.accountId())) {
                holds.add("the account of the goal \"" + goal.name() + "\"");
            }
        }
        if (repository.routes(householdId).containsKey(accountId)) {
            holds.add("a loan with a payoff route in the plan");
        }
        return holds;
    }
}
