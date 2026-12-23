package com.rankedfinance.plan;

import com.rankedfinance.user.CurrentUser;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/plan")
class PlanController {

    private final PlanService service;

    PlanController(PlanService service) {
        this.service = service;
    }

    @GetMapping
    PlanResponse plan(CurrentUser user) {
        return service.plan(user.householdId());
    }

    @PostMapping("/goals")
    @ResponseStatus(HttpStatus.CREATED)
    GoalCreated createGoal(CurrentUser user, @RequestBody GoalRequest request) {
        return new GoalCreated(service.createGoal(user.householdId(), user.id(), request));
    }

    @PatchMapping("/goals/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void updateGoal(CurrentUser user, @PathVariable UUID id, @RequestBody GoalUpdateRequest r) {
        service.updateGoal(user.householdId(), user.id(), id, r);
    }

    @DeleteMapping("/goals/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void deleteGoal(CurrentUser user, @PathVariable UUID id) {
        service.deleteGoal(user.householdId(), id);
    }

    @PutMapping("/goals/{id}/position")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void moveGoal(CurrentUser user, @PathVariable UUID id, @RequestBody GoalMoveRequest r) {
        service.moveGoal(user.householdId(), id, r);
    }

    @PutMapping("/payoff-order")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void setPayoffOrder(CurrentUser user, @RequestBody PayoffOrderRequest r) {
        service.setPayoffOrder(user.householdId(), r);
    }

    @PutMapping("/loans/{accountId}/route")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void setRoute(CurrentUser user, @PathVariable UUID accountId, @RequestBody LoanRouteRequest r) {
        service.setRoute(user.householdId(), user.id(), accountId, r);
    }
}
