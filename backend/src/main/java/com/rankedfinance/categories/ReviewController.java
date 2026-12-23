package com.rankedfinance.categories;

import com.rankedfinance.user.CurrentUser;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
class ReviewController {

    private final ReviewService service;

    ReviewController(ReviewService service) {
        this.service = service;
    }

    @GetMapping("/categories")
    List<CategoryGroupResponse> categories() {
        return service.categoryGroups();
    }

    @GetMapping("/review/count")
    ReviewCountResponse count(CurrentUser user) {
        return service.count(user.householdId(), user.id());
    }

    @GetMapping("/review/uncategorized")
    TransactionPage uncategorized(
            CurrentUser user,
            @RequestParam(required = false) String before,
            @RequestParam(required = false) Integer limit) {
        return service.uncategorized(user.householdId(), user.id(), before, limit);
    }

    @GetMapping("/review/transfers")
    TransferGroupPage transfers(
            CurrentUser user,
            @RequestParam(required = false) String before,
            @RequestParam(required = false) Integer limit) {
        return service.transferGroups(user.householdId(), user.id(), before, limit);
    }

    @PatchMapping("/transactions/{id}/category")
    TransactionRow changeCategory(
            CurrentUser user,
            @PathVariable UUID id,
            @Valid @RequestBody CategoryChangeRequest request) {
        return service.changeCategory(user.householdId(), user.id(), id, request);
    }

    @PostMapping("/transfers/{suggestionId}/confirm")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void confirm(CurrentUser user, @PathVariable UUID suggestionId) {
        service.confirmTransfer(user.householdId(), user.id(), suggestionId);
    }

    @PostMapping("/transfers/{suggestionId}/dismiss")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void dismiss(CurrentUser user, @PathVariable UUID suggestionId) {
        service.dismissTransfer(user.householdId(), user.id(), suggestionId);
    }

    /**
     * Pairs two transactions the person picked as one transfer. A transaction on someone else's
     * private account is a 404, so a private side must be the person's own.
     */
    @PostMapping("/transfers/pair")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void pair(CurrentUser user, @Valid @RequestBody TransferPairRequest request) {
        service.pairTransfer(user.householdId(), user.id(), request);
    }
}
