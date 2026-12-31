package com.rankedfinance.categories;

import com.rankedfinance.user.CurrentUser;
import java.util.List;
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

    private final TagService tags;

    AccountTransactionsController(AccountTransactionsRepository repository, TagService tags) {
        this.repository = repository;
        this.tags = tags;
    }

    /**
     * {@code q} searches merchants and descriptions. {@code tagId} (may repeat) keeps rows with any
     * of those tags, {@code untagged} rows with none; both together keep either. {@code around}
     * opens the page holding one transaction and ignores the filters.
     */
    @GetMapping
    AccountTransactionPage list(
            CurrentUser user,
            @PathVariable UUID id,
            @RequestParam(required = false) String cursor,
            @RequestParam(required = false) String q,
            @RequestParam(required = false) Integer limit,
            @RequestParam(required = false) UUID around,
            @RequestParam(required = false) List<String> tagId,
            @RequestParam(required = false) Boolean untagged) {
        if (around != null) {
            return repository.around(user.householdId(), user.id(), id, around, limit);
        }
        var tagFilter =
                new AccountTransactionsRepository.TagFilter(
                        tags.requireIds(user.householdId(), "tagId", tagId),
                        Boolean.TRUE.equals(untagged));
        return repository.page(user.householdId(), user.id(), id, cursor, q, tagFilter, limit);
    }
}
