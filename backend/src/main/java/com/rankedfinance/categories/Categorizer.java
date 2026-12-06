package com.rankedfinance.categories;

import com.rankedfinance.accounts.AccountKind;
import com.rankedfinance.categories.CategoryRule.Match;
import java.math.BigDecimal;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Applies the fixed category order: hand-set, user rule, starter rule, provider map, then
 * Uncategorized. Pure: no database, no Spring.
 */
public final class Categorizer {

    static final String PAYMENT_RECEIVED = "transfer.payment_received";

    /** Loan bills: spending when they leave cash, a transfer when they arrive on the loan. */
    static final Set<String> LOAN_PAYMENT_BILLS =
            Set.of(
                    "housing.mortgage",
                    "transport.car_payment",
                    "debt.student_loan",
                    "debt.personal_loan");

    public record TransactionFacts(
            String merchant,
            String description,
            BigDecimal amount,
            String provider,
            String providerCategory,
            AccountKind accountKind,
            CategorySource currentSource,
            UUID currentCategoryId) {}

    public record Assignment(UUID categoryId, CategorySource source) {}

    private final Map<String, UUID> idByKey = new HashMap<>();
    private final Map<UUID, String> keyById = new HashMap<>();
    private final List<CategoryRule> starterRules;
    private final ProviderCategoryMap providerMap;

    public Categorizer(
            List<Category> categories,
            List<CategoryRule> starterRules,
            ProviderCategoryMap providerMap) {
        for (Category c : categories) {
            idByKey.put(c.key(), c.id());
            keyById.put(c.id(), c.key());
        }
        this.starterRules =
                starterRules.stream()
                        .sorted(
                                Comparator.comparingInt(CategoryRule::priority)
                                        .reversed()
                                        .thenComparing(
                                                Comparator.comparingInt(
                                                                (CategoryRule r) ->
                                                                        r.pattern().length())
                                                        .reversed()))
                        .toList();
        this.providerMap = providerMap;
    }

    public Assignment categorize(TransactionFacts t, List<CategoryRule> userRules) {
        if (t.currentSource() == CategorySource.USER) {
            return new Assignment(t.currentCategoryId(), CategorySource.USER);
        }
        String merchantKey = MerchantKey.of(t.merchant(), t.description());
        boolean moneyIn = t.accountKind() == AccountKind.DEBT && t.amount().signum() > 0;

        for (CategoryRule rule : userRules) {
            if (rule.pattern().equalsIgnoreCase(merchantKey)) {
                return resolved(rule.categoryId(), CategorySource.USER_RULE, moneyIn);
            }
        }
        for (CategoryRule rule : starterRules) {
            boolean hit =
                    rule.match() == Match.EXACT
                            ? rule.pattern().equals(merchantKey)
                            : merchantKey.contains(rule.pattern());
            if (hit) {
                return resolved(rule.categoryId(), CategorySource.STARTER_RULE, moneyIn);
            }
        }
        Optional<UUID> fromProvider =
                providerMap
                        .categoryKey(t.provider(), t.providerCategory(), moneyIn)
                        .map(idByKey::get);
        if (fromProvider.isPresent()) {
            return resolved(fromProvider.get(), CategorySource.PROVIDER, moneyIn);
        }
        return new Assignment(idByKey.get(Category.UNCATEGORIZED_KEY), CategorySource.NONE);
    }

    /** A loan payment arriving on a debt account is a transfer, never a bill. */
    private Assignment resolved(UUID categoryId, CategorySource source, boolean moneyIn) {
        if (moneyIn && LOAN_PAYMENT_BILLS.contains(keyById.get(categoryId))) {
            return new Assignment(idByKey.get(PAYMENT_RECEIVED), source);
        }
        return new Assignment(categoryId, source);
    }
}
