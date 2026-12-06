package com.rankedfinance.categories;

import com.rankedfinance.errors.ApiException;
import com.rankedfinance.errors.ErrorCode;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Base64;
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

    private final ReviewRepository reviews;
    private final CategoryRepository categories;
    private final CategoryRuleRepository rules;
    private final CategorizationService categorization;
    private final MonthlyTotalsRepository monthlyTotals;
    private final TransferSuggestionRepository suggestions;
    private final TransferService transfers;

    ReviewService(
            ReviewRepository reviews,
            CategoryRepository categories,
            CategoryRuleRepository rules,
            CategorizationService categorization,
            MonthlyTotalsRepository monthlyTotals,
            TransferSuggestionRepository suggestions,
            TransferService transfers) {
        this.reviews = reviews;
        this.categories = categories;
        this.rules = rules;
        this.categorization = categorization;
        this.monthlyTotals = monthlyTotals;
        this.suggestions = suggestions;
        this.transfers = transfers;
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

    public TransactionPage uncategorized(UUID userId, String before, Integer limit) {
        int size = limit == null ? DEFAULT_LIMIT : Math.max(1, Math.min(limit, MAX_LIMIT));
        LocalDate beforeDate = null;
        UUID beforeId = null;
        if (before != null && !before.isBlank()) {
            try {
                String[] parts =
                        new String(Base64.getUrlDecoder().decode(before), StandardCharsets.UTF_8)
                                .split("\\|");
                beforeDate = LocalDate.parse(parts[0]);
                beforeId = UUID.fromString(parts[1]);
            } catch (RuntimeException e) {
                throw ApiException.invalidField("before", "That page marker isn't valid.");
            }
        }
        List<TransactionRow> rows = reviews.uncategorized(userId, beforeDate, beforeId, size + 1);
        if (rows.size() <= size) {
            return new TransactionPage(rows, null);
        }
        List<TransactionRow> items = rows.subList(0, size);
        TransactionRow last = items.get(size - 1);
        String cursor =
                Base64.getUrlEncoder()
                        .withoutPadding()
                        .encodeToString(
                                (last.date() + "|" + last.id()).getBytes(StandardCharsets.UTF_8));
        return new TransactionPage(List.copyOf(items), cursor);
    }

    public List<TransferGroupResponse> transferGroups(UUID userId) {
        List<TransferSuggestion> open = suggestions.open(userId);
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
                                .reversed()
                                .thenComparing(g -> g.out().id()))
                .toList();
    }

    @Transactional
    public TransactionRow changeCategory(UUID userId, UUID id, CategoryChangeRequest request) {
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
        // Totals last: recompute takes the per-user lock, which should be the last lock taken.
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
