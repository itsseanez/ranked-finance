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

    ReviewService(
            ReviewRepository reviews,
            CategoryRepository categories,
            CategoryRuleRepository rules,
            CategorizationService categorization,
            MonthlyTotalsRepository monthlyTotals,
            TransferSuggestionRepository suggestions,
            TransferService transfers,
            HouseholdWriteLock writeLock) {
        this.reviews = reviews;
        this.categories = categories;
        this.rules = rules;
        this.categorization = categorization;
        this.monthlyTotals = monthlyTotals;
        this.suggestions = suggestions;
        this.transfers = transfers;
        this.writeLock = writeLock;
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

    public ReviewCountResponse count(UUID userId) {
        return new ReviewCountResponse(
                reviews.countUncategorized(userId), reviews.countTransfers(userId));
    }

    private static int size(Integer limit, int defaultLimit, int maxLimit) {
        return limit == null ? defaultLimit : Math.max(1, Math.min(limit, maxLimit));
    }

    public TransactionPage uncategorized(UUID userId, String before, Integer limit) {
        int size = size(limit, DEFAULT_LIMIT, MAX_LIMIT);
        PageCursor cursor = PageCursor.parse("before", before);
        List<TransactionRow> rows =
                reviews.uncategorized(userId, cursor.date(), cursor.id(), size + 1);
        if (rows.size() <= size) {
            return new TransactionPage(rows, null);
        }
        List<TransactionRow> items = rows.subList(0, size);
        TransactionRow last = items.get(size - 1);
        return new TransactionPage(
                List.copyOf(items), new PageCursor(last.date(), last.id()).encode());
    }

    /**
     * One page of transfer cards, newest outflow first, keyset-paginated by the outflow's {@code
     * (date desc, id desc)}.
     */
    public TransferGroupPage transferGroups(UUID userId, String before, Integer limit) {
        int size = size(limit, DEFAULT_TRANSFER_LIMIT, MAX_TRANSFER_LIMIT);
        PageCursor cursor = PageCursor.parse("before", before);
        List<TransferSuggestionRepository.Outflow> outs =
                suggestions.openOutflows(userId, cursor.date(), cursor.id(), size + 1);
        boolean more = outs.size() > size;
        List<TransferSuggestionRepository.Outflow> pageOuts = more ? outs.subList(0, size) : outs;
        List<TransferGroupResponse> items =
                groups(
                        userId,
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

    private List<TransferGroupResponse> groups(UUID userId, List<UUID> outIds) {
        List<TransferSuggestion> open = suggestions.openForOutflows(userId, outIds);
        Set<UUID> ids = new HashSet<>();
        for (TransferSuggestion s : open) {
            ids.add(s.outTransactionId());
            ids.add(s.inTransactionId());
        }
        Map<UUID, TransactionRow> rows = new LinkedHashMap<>();
        reviews.byIds(userId, ids).forEach(r -> rows.put(r.id(), r));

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
    public TransactionRow changeCategory(UUID userId, UUID id, CategoryChangeRequest request) {
        // First, so a sync writing the same user's rows runs before or after, never interleaved.
        writeLock.lockForUser(userId);
        TransactionRow row =
                reviews.find(userId, id)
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
                && reviews.isMoneyInOnDebt(userId, id)) {
            chosen = categories.findByKey(Categorizer.PAYMENT_RECEIVED).orElseThrow().id();
        }
        reviews.setUserCategory(userId, id, chosen);
        // A category decides whether a row can be a transfer, so its cards are redone.
        transfers.suggest(userId, Set.of(id));
        if (always) {
            rules.saveUserRule(userId, row.merchantKey(), category.id());
            // Also refreshes the cards and totals of the rows the rule changes.
            categorization.applyNewRule(userId, row.merchantKey());
        }
        // Totals last, from the rows as changed above.
        monthlyTotals.recompute(userId, Set.of(YearMonth.from(row.date())));
        return reviews.find(userId, id).orElseThrow();
    }

    public void confirmTransfer(UUID userId, UUID suggestionId) {
        transfers.confirm(userId, suggestionId);
    }

    public void dismissTransfer(UUID userId, UUID suggestionId) {
        transfers.dismiss(userId, suggestionId);
    }
}
