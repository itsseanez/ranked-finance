package com.rankedfinance.categories;

import com.rankedfinance.user.CurrentUser;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Purchase search for the command bar. Read-only, so every role may use it. */
@RestController
@RequestMapping("/api/v1/search/transactions")
class TransactionSearchController {

    private final TransactionSearchRepository repository;

    TransactionSearchController(TransactionSearchRepository repository) {
        this.repository = repository;
    }

    @GetMapping
    TransactionSearchResult search(
            CurrentUser user,
            @RequestParam(required = false) String q,
            @RequestParam(required = false) Integer limit) {
        return repository.search(user.householdId(), user.id(), q, limit);
    }
}
