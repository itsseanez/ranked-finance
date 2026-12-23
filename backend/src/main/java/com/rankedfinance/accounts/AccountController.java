package com.rankedfinance.accounts;

import com.rankedfinance.user.CurrentUser;
import jakarta.validation.Valid;
import java.util.List;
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
@RequestMapping("/api/v1/accounts")
class AccountController {

    private final AccountService service;
    private final AccountMove move;

    AccountController(AccountService service, AccountMove move) {
        this.service = service;
        this.move = move;
    }

    @GetMapping
    List<AccountResponse> list(CurrentUser user) {
        return service.list(user.householdId(), user.id());
    }

    @GetMapping("/{id}")
    AccountResponse get(CurrentUser user, @PathVariable UUID id) {
        return service.get(user.householdId(), user.id(), id);
    }

    @GetMapping("/health")
    AccountHealthResponse health(CurrentUser user) {
        return service.health(user.householdId(), user.id());
    }

    @PostMapping("/matches")
    List<AccountMatch> matches(CurrentUser user, @Valid @RequestBody CreateManualAccountRequest r) {
        return service.matches(user.householdId(), user.id(), r);
    }

    @PostMapping("/manual")
    @ResponseStatus(HttpStatus.CREATED)
    AccountResponse createManual(
            CurrentUser user, @Valid @RequestBody CreateManualAccountRequest r) {
        return service.createManual(user, r);
    }

    @PutMapping("/residence")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void setResidence(CurrentUser user, @RequestBody ResidenceRequest r) {
        service.setResidence(user.householdId(), user.id(), r);
    }

    @PutMapping("/{id}/balance")
    AccountResponse setBalance(
            CurrentUser user, @PathVariable UUID id, @Valid @RequestBody BalanceRequest r) {
        return service.setBalance(user.householdId(), user.id(), id, r);
    }

    @PatchMapping("/{id}")
    AccountResponse update(
            CurrentUser user, @PathVariable UUID id, @RequestBody UpdateAccountRequest r) {
        return service.update(user.householdId(), user.id(), id, r);
    }

    @PostMapping("/{id}/same-as")
    AccountResponse sameAs(CurrentUser user, @PathVariable UUID id, @RequestBody SameAsRequest r) {
        return service.sameAs(user.householdId(), user.id(), id, r);
    }

    /** Owner only; anyone else gets 404. */
    @PatchMapping("/{id}/visibility")
    AccountResponse setVisibility(
            CurrentUser user, @PathVariable UUID id, @Valid @RequestBody VisibilityRequest r) {
        return service.setVisibility(user.householdId(), user.id(), id, r);
    }

    /**
     * Owner only, into another household they belong to as a member or admin. Answers with the
     * account as it now is in that household.
     */
    @PostMapping("/{id}/move")
    AccountResponse move(
            CurrentUser user, @PathVariable UUID id, @Valid @RequestBody MoveRequest r) {
        return move.move(user.householdId(), user.id(), id, r.householdId());
    }

    @PostMapping("/{id}/close")
    AccountResponse close(
            CurrentUser user, @PathVariable UUID id, @Valid @RequestBody CloseAccountRequest r) {
        return service.close(user.householdId(), user.id(), id, r.closedOn());
    }

    @PostMapping("/{id}/reopen")
    AccountResponse reopen(CurrentUser user, @PathVariable UUID id) {
        return service.reopen(user.householdId(), user.id(), id);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(CurrentUser user, @PathVariable UUID id) {
        service.delete(user.householdId(), user.id(), id);
    }
}
