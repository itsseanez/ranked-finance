package com.rankedfinance.categories;

import com.rankedfinance.user.CurrentUser;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/accounts/{id}/transactions")
class AccountTransactionsController {

    private final AccountTransactionsRepository repository;

    AccountTransactionsController(AccountTransactionsRepository repository) {
        this.repository = repository;
    }

    @GetMapping
    AccountTransactionPage list(
            CurrentUser user,
            @PathVariable UUID id,
            @RequestParam(required = false) String cursor,
            @RequestParam(required = false) String q,
            @RequestParam(required = false) Integer limit,
            @RequestParam(required = false) UUID around) {
        if (around != null) {
            return repository.around(user.householdId(), user.id(), id, around, limit);
        }
        return repository.page(user.householdId(), user.id(), id, cursor, q, limit);
    }
}
