package com.rankedfinance.categories;

import com.rankedfinance.common.HouseholdWriteLock;
import com.rankedfinance.errors.ApiException;
import com.rankedfinance.errors.ErrorCode;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The household's tags and tagging transactions. A transaction on someone else's private account is
 * a 404, as if it didn't exist. Tagging changes no category and no total, so nothing is recomputed.
 */
@Service
public class TagService {

    static final int MAX_NAME = 50;
    static final int MAX_BULK = 500;

    private final TagRepository tags;
    private final CategoryRuleRepository rules;
    private final ReviewRepository reviews;
    private final HouseholdWriteLock writeLock;

    TagService(
            TagRepository tags,
            CategoryRuleRepository rules,
            ReviewRepository reviews,
            HouseholdWriteLock writeLock) {
        this.tags = tags;
        this.rules = rules;
        this.reviews = reviews;
        this.writeLock = writeLock;
    }

    public List<TagView> list(UUID householdId, UUID viewerId) {
        return tags.list(householdId, viewerId);
    }

    /** The tag, or a 404. */
    public TagView get(UUID householdId, UUID viewerId, UUID id) {
        return tags.find(householdId, viewerId, id).orElseThrow(TagService::notFound);
    }

    /**
     * Reads a tag filter's query values. One that isn't an id of the household's tags is a {@code
     * validation_failed} on {@code field}.
     */
    public Set<UUID> requireIds(UUID householdId, String field, List<String> values) {
        if (values == null || values.isEmpty()) {
            return Set.of();
        }
        Set<UUID> ids = new HashSet<>();
        for (String text : values) {
            try {
                ids.add(UUID.fromString(text.strip()));
            } catch (IllegalArgumentException e) {
                throw unknownTag(field);
            }
        }
        requireTags(householdId, field, ids);
        return ids;
    }

    @Transactional
    public TagView create(UUID householdId, UUID viewerId, CreateTagRequest request) {
        writeLock.lock(householdId);
        String name = cleanName(request.name());
        String color =
                request.color() == null || request.color().isBlank()
                        ? TagPalette.next(tags.colors(householdId))
                        : cleanColor(request.color());
        return get(householdId, viewerId, tags.create(householdId, name, color));
    }

    @Transactional
    public TagView update(UUID householdId, UUID viewerId, UUID id, UpdateTagRequest request) {
        writeLock.lock(householdId);
        TagView current = get(householdId, viewerId, id);
        if (request.name() == null && request.color() == null) {
            throw ApiException.invalidField("name", "Send a new name, a new color, or both.");
        }
        tags.update(
                householdId,
                id,
                request.name() == null ? current.name() : cleanName(request.name()),
                request.color() == null ? current.color() : cleanColor(request.color()));
        return get(householdId, viewerId, id);
    }

    @Transactional
    public void delete(UUID householdId, UUID id) {
        writeLock.lock(householdId);
        if (!tags.delete(householdId, id)) {
            throw notFound();
        }
    }

    /**
     * Every transaction and rule with tag {@code id} gets the target tag; {@code id} is deleted.
     */
    @Transactional
    public TagView merge(UUID householdId, UUID viewerId, UUID id, MergeTagRequest request) {
        writeLock.lock(householdId);
        UUID target = request.targetTagId();
        if (target == null) {
            throw ApiException.invalidField("targetTagId", "Pick a tag to merge into.");
        }
        if (target.equals(id)) {
            throw ApiException.invalidField("targetTagId", "Pick a different tag to merge into.");
        }
        get(householdId, viewerId, id);
        get(householdId, viewerId, target);
        tags.merge(householdId, id, target);
        return get(householdId, viewerId, target);
    }

    /** Sets one transaction's tags and, when asked, makes its merchant's rule add them too. */
    @Transactional
    public TransactionRow setTransactionTags(
            UUID householdId,
            UUID viewerId,
            UUID transactionId,
            SetTransactionTagsRequest request) {
        // First, so a sync writing the same household's rows runs before or after.
        writeLock.lock(householdId);
        TransactionRow row =
                reviews.find(householdId, viewerId, transactionId)
                        .orElseThrow(TagService::noTransaction);
        if (request.tagIds() == null) {
            throw ApiException.invalidField("tagIds", "Send the transaction's tags.");
        }
        Set<UUID> tagIds = idSet("tagIds", request.tagIds());
        requireTags(householdId, "tagIds", tagIds);
        boolean always = Boolean.TRUE.equals(request.alwaysForMerchant());
        if (always && row.merchantKey().isBlank()) {
            throw ApiException.invalidField(
                    "alwaysForMerchant", "This transaction has no merchant to make a rule for.");
        }
        if (always && tagIds.isEmpty()) {
            throw ApiException.invalidField("tagIds", "Pick the tags to always add.");
        }
        tags.setTransactionTags(householdId, transactionId, tagIds);
        if (always) {
            // The categories stay as they are: only the rule's tags are applied, not the pipeline.
            CategoryRule rule = rules.ensureUserRule(householdId, row.merchantKey());
            tags.addRuleTags(householdId, rule.id(), tagIds);
            tags.applyTagRulesForMerchant(householdId, row.merchantKey());
        }
        return tags.attach(householdId, List.of(row)).getFirst();
    }

    /** All or nothing: one transaction the viewer doesn't see refuses the whole request. */
    @Transactional
    public void updateTransactionTags(
            UUID householdId, UUID viewerId, BulkTransactionTagsRequest request) {
        writeLock.lock(householdId);
        Set<UUID> ids = idSet("transactionIds", request.transactionIds());
        if (ids.isEmpty() || ids.size() > MAX_BULK) {
            throw ApiException.invalidField(
                    "transactionIds", "Pick 1 to " + MAX_BULK + " transactions.");
        }
        Set<UUID> add = idSet("addTagIds", request.addTagIds());
        Set<UUID> remove = idSet("removeTagIds", request.removeTagIds());
        if (add.isEmpty() && remove.isEmpty()) {
            throw ApiException.invalidField("addTagIds", "Pick a tag to add or remove.");
        }
        if (add.stream().anyMatch(remove::contains)) {
            throw ApiException.invalidField(
                    "removeTagIds", "A tag can't be both added and removed.");
        }
        requireTags(householdId, "addTagIds", add);
        requireTags(householdId, "removeTagIds", remove);
        if (reviews.byIds(householdId, viewerId, ids).size() != ids.size()) {
            throw noTransaction();
        }
        tags.bulkUpdateTags(householdId, ids, add, remove);
    }

    private void requireTags(UUID householdId, String field, Collection<UUID> ids) {
        if (tags.findByIds(householdId, ids).size() != ids.size()) {
            throw unknownTag(field);
        }
    }

    private static Set<UUID> idSet(String field, List<UUID> ids) {
        if (ids == null) {
            return Set.of();
        }
        if (ids.stream().anyMatch(Objects::isNull)) {
            throw ApiException.invalidField(field, "An id is missing.");
        }
        return new HashSet<>(ids);
    }

    private static String cleanName(String raw) {
        String name = raw == null ? "" : raw.strip();
        if (name.isEmpty() || name.length() > MAX_NAME) {
            throw ApiException.invalidField(
                    "name", "A tag's name must be 1 to " + MAX_NAME + " characters.");
        }
        return name;
    }

    private static String cleanColor(String color) {
        if (!TagPalette.isValid(color)) {
            throw ApiException.invalidField("color", "Pick one of the tag colors.");
        }
        return color;
    }

    private static ApiException unknownTag(String field) {
        return ApiException.invalidField(field, "Pick one of your household's tags.");
    }

    private static ApiException notFound() {
        return new ApiException(ErrorCode.NOT_FOUND, "That tag doesn't exist.");
    }

    private static ApiException noTransaction() {
        return new ApiException(ErrorCode.NOT_FOUND, "That transaction doesn't exist.");
    }
}
