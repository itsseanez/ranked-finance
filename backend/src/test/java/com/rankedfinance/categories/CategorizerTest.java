package com.rankedfinance.categories;

import static org.assertj.core.api.Assertions.assertThat;

import com.rankedfinance.accounts.AccountKind;
import com.rankedfinance.categories.Categorizer.Assignment;
import com.rankedfinance.categories.Categorizer.TransactionFacts;
import com.rankedfinance.categories.CategoryRule.Match;
import java.math.BigDecimal;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class CategorizerTest {

    private final Map<String, UUID> ids = new HashMap<>();

    private UUID id(String key) {
        return ids.computeIfAbsent(key, k -> UUID.randomUUID());
    }

    private Category cat(String key, CategoryKind kind) {
        return new Category(id(key), key, key, null, kind, 0);
    }

    private final List<Category> categories =
            List.of(
                    cat("uncategorized", CategoryKind.SPENDING),
                    cat("food.groceries", CategoryKind.SPENDING),
                    cat("food.restaurants", CategoryKind.SPENDING),
                    cat("food.coffee", CategoryKind.SPENDING),
                    cat("shopping.clothing", CategoryKind.SPENDING),
                    cat("housing.mortgage", CategoryKind.SPENDING),
                    cat("transport.car_payment", CategoryKind.SPENDING),
                    cat("debt.student_loan", CategoryKind.SPENDING),
                    cat("debt.personal_loan", CategoryKind.SPENDING),
                    cat("transfer.payment_received", CategoryKind.TRANSFER));

    private CategoryRule rule(String pattern, Match match, String key, int priority) {
        return new CategoryRule(UUID.randomUUID(), null, pattern, match, id(key), priority);
    }

    private Categorizer categorizer(CategoryRule... starter) {
        return new Categorizer(categories, List.of(starter), ProviderCategoryMap.load());
    }

    private TransactionFacts facts(
            String merchant,
            String amount,
            String providerCategory,
            AccountKind kind,
            CategorySource currentSource,
            String currentKey) {
        return new TransactionFacts(
                merchant,
                merchant,
                new BigDecimal(amount),
                "plaid",
                providerCategory,
                kind,
                currentSource,
                currentKey == null ? null : id(currentKey));
    }

    private TransactionFacts simple(String merchant, String providerCategory) {
        return facts(
                merchant, "-10.00", providerCategory, AccountKind.CASH, CategorySource.NONE, null);
    }

    @Test
    void handSetCategoryIsNeverChanged() {
        var starter = rule("COSTCO", Match.CONTAINS, "food.groceries", 10);
        var t =
                facts(
                        "COSTCO",
                        "-10.00",
                        null,
                        AccountKind.CASH,
                        CategorySource.USER,
                        "shopping.clothing");
        assertThat(categorizer(starter).categorize(t, List.of()))
                .isEqualTo(new Assignment(id("shopping.clothing"), CategorySource.USER));
    }

    @Test
    void userRuleBeatsStarterRule() {
        var starter = rule("COSTCO", Match.CONTAINS, "food.groceries", 10);
        var user =
                new CategoryRule(
                        UUID.randomUUID(),
                        UUID.randomUUID(),
                        "COSTCO",
                        Match.EXACT,
                        id("shopping.clothing"),
                        0);
        assertThat(categorizer(starter).categorize(simple("Costco", null), List.of(user)))
                .isEqualTo(new Assignment(id("shopping.clothing"), CategorySource.USER_RULE));
    }

    @Test
    void starterRuleBeatsProvider() {
        var starter = rule("STARBUCKS", Match.CONTAINS, "food.coffee", 10);
        assertThat(
                        categorizer(starter)
                                .categorize(
                                        simple(
                                                "Starbucks 123",
                                                "FOOD_AND_DRINK/FOOD_AND_DRINK_RESTAURANT"),
                                        List.of()))
                .isEqualTo(new Assignment(id("food.coffee"), CategorySource.STARTER_RULE));
    }

    @Test
    void providerIsUsedWhenNoRuleMatches() {
        assertThat(
                        categorizer()
                                .categorize(
                                        simple(
                                                "Corner Shop",
                                                "FOOD_AND_DRINK/FOOD_AND_DRINK_GROCERIES"),
                                        List.of()))
                .isEqualTo(new Assignment(id("food.groceries"), CategorySource.PROVIDER));
    }

    @Test
    void nothingMatchingIsUncategorized() {
        assertThat(categorizer().categorize(simple("Mystery", null), List.of()))
                .isEqualTo(new Assignment(id(Category.UNCATEGORIZED_KEY), CategorySource.NONE));
    }

    @Test
    void longestStarterPatternWinsATie() {
        var shortRule = rule("SHELL", Match.CONTAINS, "food.restaurants", 10);
        var longRule = rule("SHELL OIL", Match.CONTAINS, "food.coffee", 10);
        assertThat(
                        categorizer(shortRule, longRule)
                                .categorize(simple("Shell Oil 55", null), List.of()))
                .isEqualTo(new Assignment(id("food.coffee"), CategorySource.STARTER_RULE));
    }

    @Test
    void higherPriorityBeatsALongerPattern() {
        var generic = rule("CARD PAYMENT", Match.CONTAINS, "food.restaurants", -10);
        var specific = rule("GEICO", Match.CONTAINS, "food.coffee", 0);
        assertThat(
                        categorizer(generic, specific)
                                .categorize(simple("GEICO CARD PAYMENT", null), List.of()))
                .isEqualTo(new Assignment(id("food.coffee"), CategorySource.STARTER_RULE));
    }

    @Test
    void containsPatternMatchesOnlyWholeWords() {
        var conEd = rule("CON ED", Match.CONTAINS, "food.coffee", 0);
        var adp = rule("ADP", Match.CONTAINS, "food.groceries", 0);
        Categorizer c = categorizer(conEd, adp);
        var starter = new Assignment(id("food.coffee"), CategorySource.STARTER_RULE);

        assertThat(c.categorize(simple("BACON EDDIE'S", null), List.of()).source())
                .isEqualTo(CategorySource.NONE);
        assertThat(c.categorize(simple("GRADPOINT", null), List.of()).source())
                .isEqualTo(CategorySource.NONE);
        assertThat(c.categorize(simple("CON ED OF NY", null), List.of())).isEqualTo(starter);
        assertThat(c.categorize(simple("PAY CON ED", null), List.of())).isEqualTo(starter);
        // A later whole-word hit counts even when an earlier one is inside a word.
        assertThat(c.categorize(simple("GRADP ADP-PAYROLL", null), List.of()))
                .isEqualTo(new Assignment(id("food.groceries"), CategorySource.STARTER_RULE));
    }

    @Test
    void refundKeepsItsSpendingCategory() {
        var t =
                facts(
                        "Corner Shop",
                        "25.00",
                        "FOOD_AND_DRINK/FOOD_AND_DRINK_GROCERIES",
                        AccountKind.CASH,
                        CategorySource.NONE,
                        null);
        assertThat(categorizer().categorize(t, List.of()))
                .isEqualTo(new Assignment(id("food.groceries"), CategorySource.PROVIDER));
    }

    @Test
    void ruleMatchedPaymentArrivingOnADebtAccountIsNotSpending() {
        var starter = rule("ROCKET MORTGAGE", Match.CONTAINS, "housing.mortgage", 10);
        var t =
                facts(
                        "Rocket Mortgage",
                        "1500.00",
                        null,
                        AccountKind.DEBT,
                        CategorySource.NONE,
                        null);
        assertThat(categorizer(starter).categorize(t, List.of()))
                .isEqualTo(
                        new Assignment(
                                id("transfer.payment_received"), CategorySource.STARTER_RULE));
    }

    @Test
    void refundOnACardStaysSpending() {
        var t =
                facts(
                        "Gap",
                        "25.00",
                        "GENERAL_MERCHANDISE/GENERAL_MERCHANDISE_CLOTHING_AND_ACCESSORIES",
                        AccountKind.DEBT,
                        CategorySource.NONE,
                        null);
        assertThat(categorizer().categorize(t, List.of()))
                .isEqualTo(new Assignment(id("shopping.clothing"), CategorySource.PROVIDER));
    }

    @Test
    void handSetLoanCategoryOnADebtAccountIsNotChanged() {
        var t =
                facts(
                        "Bank",
                        "100.00",
                        null,
                        AccountKind.DEBT,
                        CategorySource.USER,
                        "housing.mortgage");
        assertThat(categorizer().categorize(t, List.of()))
                .isEqualTo(new Assignment(id("housing.mortgage"), CategorySource.USER));
    }

    @Test
    void aRuleThatOnlyAddsTagsDecidesNoCategory() {
        var starter = rule("COSTCO", Match.CONTAINS, "food.groceries", 10);
        var tagsOnly =
                new CategoryRule(
                        UUID.randomUUID(), UUID.randomUUID(), "COSTCO", Match.EXACT, null, 0);
        assertThat(categorizer(starter).categorize(simple("Costco", null), List.of(tagsOnly)))
                .isEqualTo(new Assignment(id("food.groceries"), CategorySource.STARTER_RULE));
    }
}
