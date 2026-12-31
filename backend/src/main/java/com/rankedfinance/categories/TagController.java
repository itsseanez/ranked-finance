package com.rankedfinance.categories;

import com.rankedfinance.user.CurrentUser;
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

/** The household's tags, and tagging transactions. Guests only read (SecurityConfig). */
@RestController
@RequestMapping("/api/v1")
class TagController {

    private final TagService service;

    TagController(TagService service) {
        this.service = service;
    }

    @GetMapping("/tags")
    List<TagView> tags(CurrentUser user) {
        return service.list(user.householdId(), user.id());
    }

    @PostMapping("/tags")
    @ResponseStatus(HttpStatus.CREATED)
    TagView createTag(CurrentUser user, @RequestBody CreateTagRequest request) {
        return service.create(user.householdId(), user.id(), request);
    }

    @PatchMapping("/tags/{id}")
    TagView updateTag(
            CurrentUser user, @PathVariable UUID id, @RequestBody UpdateTagRequest request) {
        return service.update(user.householdId(), user.id(), id, request);
    }

    @DeleteMapping("/tags/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void deleteTag(CurrentUser user, @PathVariable UUID id) {
        service.delete(user.householdId(), id);
    }

    @PostMapping("/tags/{id}/merge")
    TagView mergeTag(
            CurrentUser user, @PathVariable UUID id, @RequestBody MergeTagRequest request) {
        return service.merge(user.householdId(), user.id(), id, request);
    }

    @PutMapping("/transactions/{id}/tags")
    TransactionRow setTransactionTags(
            CurrentUser user,
            @PathVariable UUID id,
            @RequestBody SetTransactionTagsRequest request) {
        return service.setTransactionTags(user.householdId(), user.id(), id, request);
    }

    @PostMapping("/transactions/tags")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void updateTransactionTags(CurrentUser user, @RequestBody BulkTransactionTagsRequest request) {
        service.updateTransactionTags(user.householdId(), user.id(), request);
    }
}
