package com.rankedfinance.plan;

import com.rankedfinance.user.CurrentUser;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** Settings, Income. Guests read it; SecurityConfig refuses their writes. */
@RestController
@RequestMapping("/api/v1/plan/income-sources")
class IncomeSourceController {

    private final IncomeSourceService service;

    IncomeSourceController(IncomeSourceService service) {
        this.service = service;
    }

    @GetMapping
    IncomeSourcesResponse incomeSources(CurrentUser user) {
        return service.list(user.householdId());
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    IncomeSourceCreated createIncomeSource(
            CurrentUser user, @RequestBody IncomeSourceRequest request) {
        return new IncomeSourceCreated(service.create(user.householdId(), user.id(), request));
    }

    @PatchMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void updateIncomeSource(
            CurrentUser user, @PathVariable UUID id, @RequestBody IncomeSourceUpdateRequest r) {
        service.update(user.householdId(), user.id(), id, r);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void deleteIncomeSource(CurrentUser user, @PathVariable UUID id) {
        service.delete(user.householdId(), id);
    }

    @PostMapping("/proposals/dismiss")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void dismissIncomeProposal(CurrentUser user, @RequestBody IncomeProposalDismissRequest r) {
        service.dismissProposal(user.householdId(), r.matchKey());
    }
}
