package com.rankedfinance.categories;

import com.rankedfinance.common.HouseholdWriteLock;
import com.rankedfinance.errors.ApiException;
import com.rankedfinance.errors.ErrorCode;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** What the Money page's Review list needs: the queues, and fixing what is in them. */
@Service
public class ReviewService {

    static final int DEFAULT_LIMIT = 50;
    static final int MAX_LIMIT = 200;
    static final int DEFAULT_TRANSFER_LIMIT = 20;
    static final int MAX_TRANSFER_LIMIT = 100;

    private final ReviewRepository reviews;
    private final CategoryRepository categories;
    private final CategoryRuleRepository rules;
    private final CategorizationService categorization;
    private final MonthlyTotalsRepository monthlyTotals;
    private final TransferSuggestionRepository suggestions;
    private final TransferService transfers;
    private final HouseholdWriteLock writeLock;
    private final TagRepository tags;

    ReviewService(
            ReviewRepository reviews,
            CategoryRepository categories,
            CategoryRuleRepository rules,
            CategorizationService categorization,
            MonthlyTotalsRepository monthlyTotals,
            TransferSuggestionRepository suggestions,
            TransferService transfers,
            HouseholdWriteLock writeLock,
            TagRepository tags) {
        this.reviews = reviews;
        this.categories = categories;
        this.rules = rules;
        this.categorization = categorization;
        this.monthlyTotals = monthlyTotals;
        this.suggestions = suggestions;
        this.transfers = transfers;
        this.writeLock = writeLock;
        this.tags = tags;
    }

    /**
     * The categories the owner can pick: groups in position order, each with its categories in
     * position order. Uncategorized can't be picked (changeCategory rejects it), so it is left out,
     * and so is a group left with nothing to pick.
     */
    public List<CategoryGroupResponse> categoryGroups() {
        List<Category> all = categories.findAll();
        Map<UUID, List<CategoryResponse>> children = new LinkedHashMap<>();
        for (Category c : all) {
            if (c.parentId() != null && !Category.UNCATEGORIZED_KEY.equals(c.key())) {
                children.computeIfAbsent(c.parentId(), k -> new ArrayList<>())
                        .add(new CategoryResponse(c.key(), c.name()));
            }
        }
        return all.stream()
                .filter(c -> c.parentId() == null && children.containsKey(c.id()))
                .map(
                        g ->
                                new CategoryGroupResponse(
                                        g.key(), g.name(), g.kind(), children.get(g.id())))
                .toList();
    }

    /** What the viewer has to review: rows and suggestions on accounts they see. */
    public ReviewCountResponse count(UUID householdId, UUID viewerId) {
        return new ReviewCountResponse(
                reviews.countUncategorized(householdId, viewerId),
                reviews.countTransfers(householdId, viewerId));
    }

    private static int size(Integer limit, int defaultLimit, int maxLimit) {
        return limit == null ? defaultLimit : Math.max(1, Math.min(limit, maxLimit));
    }

    public TransactionPage uncategorized(
            UUID householdId, UUID viewerId, String before, Integer limit) {
        int size = size(limit, DEFAULT_LIMIT, MAX_LIMIT);
        PageCursor cursor = PageCursor.parse("before", before);
        List<TransactionRow> rows =
                reviews.uncategorized(householdId, viewerId, cursor.date(), cursor.id(), size + 1);
        if (rows.size() <= size) {
            return new TransactionPage(tags.attach(householdId, rows), null);
        }
        List<TransactionRow> items = rows.subList(0, size);
        TransactionRow last = items.get(size - 1);
        return new TransactionPage(
                tags.attach(householdId, items), new PageCursor(last.date(), last.id()).encode());
    }

    /**
     * One page of transfer cards, newest outflow first, keyset-paginated by the outflow's {@code
     * (date desc, id desc)}. Only suggestions whose two halves the viewer sees: one touching a
     * private account is its owner's.
     */
    public TransferGroupPage transferGroups(
            UUID householdId, UUID viewerId, String before, Integer limit) {
        int size = size(limit, DEFAULT_TRANSFER_LIMIT, MAX_TRANSFER_LIMIT);
        PageCursor cursor = PageCursor.parse("before", before);
        List<TransferSuggestionRepository.Outflow> outs =
                suggestions.openOutflows(
                        householdId, viewerId, cursor.date(), cursor.id(), size + 1);
        boolean more = outs.size() > size;
        List<TransferSuggestionRepository.Outflow> pageOuts = more ? outs.subList(0, size) : outs;
        List<TransferGroupResponse> items =
                groups(
                        householdId,
                        viewerId,
                        pageOuts.stream().map(TransferSuggestionRepository.Outflow::id).toList());
        String next = null;
        if (more) {
            // The cursor is the last outflow asked for, even if its card was dropped below. Its
            // date comes from the same read, so a sync deleting the row meanwhile can't break it.
            TransferSuggestionRepository.Outflow last = pageOuts.getLast();
            next = new PageCursor(last.date(), last.id()).encode();
        }
        return new TransferGroupPage(items, next);
    }

    private List<TransferGroupResponse> groups(UUID householdId, UUID viewerId, List<UUID> outIds) {
        List<TransferSuggestion> open = suggestions.openForOutflows(householdId, viewerId, outIds);
        Set<UUID> ids = new HashSet<>();
        for (TransferSuggestion s : open) {
            ids.add(s.outTransactionId());
            ids.add(s.inTransactionId());
        }
        Map<UUID, TransactionRow> rows = new LinkedHashMap<>();
        tags.attach(householdId, reviews.byIds(householdId, viewerId, ids))
                .forEach(r -> rows.put(r.id(), r));

        Map<UUID, List<TransferCandidate>> byOut = new LinkedHashMap<>();
        for (TransferSuggestion s : open) {
            TransactionRow in = rows.get(s.inTransactionId());
            if (in != null && rows.containsKey(s.outTransactionId())) {
                byOut.computeIfAbsent(s.outTransactionId(), k -> new ArrayList<>())
                        .add(new TransferCandidate(s.id(), in));
            }
        }
        return byOut.entrySet().stream()
                .map(
                        e -> {
                            TransactionRow out = rows.get(e.getKey());
                            List<TransferCandidate> candidates =
                                    e.getValue().stream()
                                            .sorted(
                                                    Comparator.comparingLong(
                                                                    (TransferCandidate c) ->
                                                                            Math.abs(
                                                                                    ChronoUnit.DAYS
                                                                                            .between(
                                                                                                    out
                                                                                                            .date(),
                                                                                                    c.in().date())))
                                                            .thenComparing(c -> c.suggestionId()))
                                            .toList();
                            return new TransferGroupResponse(out, candidates);
                        })
                .sorted(
                        Comparator.comparing((TransferGroupResponse g) -> g.out().date())
                                .thenComparing(g -> g.out().id(), ReviewService::compareUuids)
                                .reversed())
                .toList();
    }

    // Postgres orders uuids by their bytes, unsigned; UUID.compareTo compares signed longs, which
    // disagrees for ids whose first bit is set, so the page order uses the database's order.
    private static int compareUuids(UUID a, UUID b) {
        int high = Long.compareUnsigned(a.getMostSignificantBits(), b.getMostSignificantBits());
        return high != 0
                ? high
                : Long.compareUnsigned(a.getLeastSignificantBits(), b.getLeastSignificantBits());
    }

    @Transactional
    public TransactionRow changeCategory(
            UUID householdId, UUID viewerId, UUID id, CategoryChangeRequest request) {
        // First, so a sync writing the same household's rows runs before or after, never
        // interleaved.
        writeLock.lock(householdId);
        // A row on someone else's private account is a 404, as if it didn't exist.
        TransactionRow row =
                reviews.find(householdId, viewerId, id)
                        .orElseThrow(
                                () ->
                                        new ApiException(
                                                ErrorCode.NOT_FOUND,
                                                "That transaction doesn't exist."));
        Category category =
                categories
                        .findByKey(request.categoryKey())
                        .orElseThrow(
                                () ->
                                        ApiException.invalidField(
                                                "categoryKey", "That category doesn't exist."));
        if (category.parentId() == null || Category.UNCATEGORIZED_KEY.equals(category.key())) {
            throw ApiException.invalidField(
                    "categoryKey", "Pick a specific category, not a group or Uncategorized.");
        }
        boolean always = Boolean.TRUE.equals(request.alwaysForMerchant());
        if (always && row.merchantKey().isBlank()) {
            throw ApiException.invalidField(
                    "alwaysForMerchant", "This transaction has no merchant to make a rule for.");
        }
        // A loan bill picked for a payment arriving on the loan would cancel the bill counted on
        // the cash side, so it is stored as the transfer it is (same rule as the pipeline).
        UUID chosen = category.id();
        if (Categorizer.LOAN_PAYMENT_BILLS.contains(category.key())
                && reviews.isMoneyInOnDebt(householdId, id)) {
            chosen = categories.findByKey(Categorizer.PAYMENT_RECEIVED).orElseThrow().id();
        }
        reviews.setUserCategory(householdId, id, chosen);
        // A category decides whether a row can be a transfer, so its cards are redone.
        transfers.suggest(householdId, Set.of(id));
        if (always) {
            // A household rule: it applies to every account of the household, private ones too.
            rules.saveUserRule(householdId, row.merchantKey(), category.id());
            // Also refreshes the cards and totals of the rows the rule changes.
            categorization.applyNewRule(householdId, row.merchantKey());
        }
        // Totals last, from the rows as changed above.
        monthlyTotals.recompute(householdId, Set.of(YearMonth.from(row.date())));
        return tags.attach(
                        householdId, List.of(reviews.find(householdId, viewerId, id).orElseThrow()))
                .getFirst();
    }

    public void confirmTransfer(UUID householdId, UUID viewerId, UUID suggestionId) {
        transfers.confirm(householdId, viewerId, suggestionId);
    }

    public void dismissTransfer(UUID householdId, UUID viewerId, UUID suggestionId) {
        transfers.dismiss(householdId, viewerId, suggestionId);
    }

    public void pairTransfer(UUID householdId, UUID viewerId, TransferPairRequest request) {
        transfers.pairByHand(
                householdId, viewerId, request.outTransactionId(), request.inTransactionId());
    }
}
