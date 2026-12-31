package com.rankedfinance.categories;

import static org.assertj.core.api.Assertions.assertThat;

import com.rankedfinance.TestHousehold;
import com.rankedfinance.TestOwner;
import com.rankedfinance.TestcontainersConfiguration;
import com.rankedfinance.accounts.AccountKind;
import com.rankedfinance.accounts.AccountRepository;
import com.rankedfinance.accounts.NewLinkedAccount;
import com.rankedfinance.accounts.NewManualAccount;
import com.rankedfinance.accounts.UpdateReminder;
import com.rankedfinance.sync.ConnectionRepository;
import com.rankedfinance.sync.ProviderTransaction;
import com.rankedfinance.sync.TransactionRepository;
import com.rankedfinance.user.UserRepository;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jdbc.test.autoconfigure.JdbcTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;

@JdbcTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({
    com.rankedfinance.common.HouseholdWriteLock.class,
    TestcontainersConfiguration.class,
    CategorizationService.class,
    TransferService.class,
    TransferSuggestionRepository.class,
    MonthlyTotalsRepository.class,
    CategoryRepository.class,
    CategoryRuleRepository.class,
    TagRepository.class,
    StarterData.class,
    TransactionRepository.class,
    ConnectionRepository.class,
    AccountRepository.class,
    UserRepository.class
})
class CategorizationServiceTest {

    static final LocalDate DEC_4 = LocalDate.of(2026, 12, 4);
    static final LocalDate NOV_20 = LocalDate.of(2026, 11, 20);

    @Autowired CategorizationService service;
    @Autowired CategoryRepository categories;
    @Autowired CategoryRuleRepository rules;
    @Autowired TagRepository tags;
    @Autowired StarterData starterData;
    @Autowired TransactionRepository transactions;
    @Autowired ConnectionRepository connections;
    @Autowired AccountRepository accounts;
    @Autowired MonthlyTotalsRepository monthlyTotals;
    @Autowired JdbcClient jdbc;

    UUID owner;
    UUID household;
    UUID linked;
    UUID manual;

    @BeforeEach
    void setUp() {
        starterData.load();
        owner = TestOwner.create(jdbc);
        household = TestOwner.householdOf(jdbc, owner);
        TestHousehold.enter(household);
        UUID connectionId =
                connections.insert(
                        TestOwner.householdOf(jdbc, owner),
                        owner,
                        "plaid",
                        "item-1",
                        "ins_1",
                        "Bank",
                        new byte[] {1});
        linked =
                accounts.insertLinked(
                        TestOwner.householdOf(jdbc, owner),
                        owner,
                        new NewLinkedAccount(
                                connectionId,
                                "acc-1",
                                "Checking",
                                "Bank",
                                "0000",
                                "depository",
                                "checking",
                                AccountKind.CASH,
                                true,
                                "USD",
                                null,
                                null,
                                null,
                                null,
                                null,
                                null));
        manual =
                accounts.insertManual(
                        TestOwner.householdOf(jdbc, owner),
                        owner,
                        new NewManualAccount(
                                "Wallet",
                                null,
                                null,
                                AccountKind.CASH,
                                "USD",
                                null,
                                null,
                                UpdateReminder.MONTHLY));
    }

    private static ProviderTransaction tx(
            String id, LocalDate date, String amount, String merchant, String providerCategory) {
        return new ProviderTransaction(
                id,
                "acc-1",
                date,
                null,
                new BigDecimal(amount),
                "USD",
                false,
                null,
                merchant,
                merchant,
                providerCategory,
                null);
    }

    private UUID save(UUID accountId, ProviderTransaction t) {
        return transactions.upsert(household, accountId, t).id();
    }

    private UUID categoryId(String key) {
        return categories.findByKey(key).orElseThrow().id();
    }

    /** The row's category key and source, as "key/source". */
    private String categoryOf(UUID id) {
        return jdbc.sql(
                        """
                        select c.key || '/' || t.category_source
                        from transactions t join categories c on c.id = t.category_id
                        where t.household_id = :h and t.id = :id
                        """)
                .param("h", TestOwner.householdOf(jdbc, owner))
                .param("id", id)
                .query(String.class)
                .single();
    }

    private void setByHand(UUID id, String key) {
        jdbc.sql(
                        """
                        update transactions set category_id = :c, category_source = 'user'
                        where household_id = :h and id = :id
                        """)
                .param("c", categoryId(key))
                .param("h", TestOwner.householdOf(jdbc, owner))
                .param("id", id)
                .update();
    }

    @Test
    void newRowsGetCategories() {
        UUID coffee = save(linked, tx("t-1", DEC_4, "-4.50", "Cafe", "FOOD_AND_DRINK/COFFEE"));
        UUID pay = save(linked, tx("t-2", DEC_4, "2000.00", "ACME PAYROLL", null));
        UUID unknown = save(linked, tx("t-3", DEC_4, "-1.00", "Zzyzx", null));

        service.categorize(household, Set.of(coffee, pay, unknown));

        assertThat(categoryOf(coffee)).isEqualTo("food.restaurants/provider");
        assertThat(categoryOf(pay)).isEqualTo("income.paycheck/starter_rule");
        assertThat(categoryOf(unknown)).isEqualTo("uncategorized/none");
    }

    @Test
    void handSetCategorySurvivesAProviderUpdate() {
        UUID id = save(linked, tx("t-1", DEC_4, "-4.50", "Cafe", "FOOD_AND_DRINK/COFFEE"));
        service.categorize(household, Set.of(id));
        setByHand(id, "food.groceries");

        UUID again = save(linked, tx("t-1", DEC_4, "-5.25", "Cafe", "FOOD_AND_DRINK/COFFEE"));
        service.categorize(household, Set.of(again));

        assertThat(again).isEqualTo(id);
        assertThat(categoryOf(id)).isEqualTo("food.groceries/user");
    }

    @Test
    void newRuleRecategorizesPastRowsButNotHandSetOnes() {
        UUID past = save(linked, tx("t-1", NOV_20, "-6.00", "Blue Bottle #123", null));
        UUID handSet = save(linked, tx("t-2", DEC_4, "-6.00", "BLUE BOTTLE", null));
        UUID other = save(linked, tx("t-3", DEC_4, "-6.00", "Philz", null));
        service.categorize(household, Set.of(past, handSet, other));
        setByHand(handSet, "food.restaurants");
        rules.saveUserRule(household, "BLUE BOTTLE", categoryId("food.groceries"));

        Set<YearMonth> months = service.applyNewRule(household, "BLUE BOTTLE");

        assertThat(categoryOf(past)).isEqualTo("food.groceries/user_rule");
        assertThat(categoryOf(handSet)).isEqualTo("food.restaurants/user");
        assertThat(categoryOf(other)).isEqualTo("uncategorized/none");
        assertThat(months).containsExactly(YearMonth.of(2026, 11));
        // The rule's rows moved from Uncategorized to Groceries, and the totals followed.
        assertThat(
                        monthlyTotals.forMonth(household, YearMonth.of(2026, 11)).stream()
                                .map(t -> t.categoryKey() + "=" + t.amount())
                                .toList())
                .containsExactly("food.groceries=-6.00");
    }

    @Test
    void manualAccountRowsUseRulesOnly() {
        UUID coffee = save(manual, tx("m-1", DEC_4, "-4.50", "Cafe", "FOOD_AND_DRINK/COFFEE"));
        UUID pay = save(manual, tx("m-2", DEC_4, "2000.00", "ACME PAYROLL", null));

        service.categorize(household, Set.of(coffee, pay));

        assertThat(categoryOf(coffee)).isEqualTo("uncategorized/none");
        assertThat(categoryOf(pay)).isEqualTo("income.paycheck/starter_rule");
    }

    @Test
    void recategorizeAllPicksUpANewRule() {
        UUID id = save(linked, tx("t-1", DEC_4, "-6.00", "Philz", null));
        service.categorize(household, Set.of(id));
        rules.saveUserRule(household, "PHILZ", categoryId("food.groceries"));

        service.recategorizeAll(household);

        assertThat(categoryOf(id)).isEqualTo("food.groceries/user_rule");
    }

    private String keyOf(UUID id) {
        return jdbc.sql(
                        "select merchant_key from transactions where household_id = :h and id = :id")
                .param("h", TestOwner.householdOf(jdbc, owner))
                .param("id", id)
                .query(String.class)
                .optional()
                .orElse(null);
    }

    @Test
    void syncedRowsGetTheirMerchantKey() {
        UUID a = save(linked, tx("t-1", DEC_4, "-4.50", "SQ *Blue Bottle #123", null));
        UUID b = save(linked, tx("t-2", DEC_4, "-4.50", "Philz", null));
        UUID handSet = save(linked, tx("t-3", DEC_4, "-4.50", "Peets", null));
        service.categorize(household, Set.of(handSet));
        setByHand(handSet, "food.restaurants");

        service.categorize(household, Set.of(a, b, handSet));

        assertThat(keyOf(a))
                .isEqualTo(MerchantKey.of("SQ *Blue Bottle #123", "SQ *Blue Bottle #123"));
        assertThat(keyOf(a)).isEqualTo("BLUE BOTTLE");
        assertThat(keyOf(b)).isEqualTo("PHILZ");
        assertThat(keyOf(handSet)).isEqualTo("PEETS");
    }

    @Test
    void newRuleAppliesThroughTheStoredKey() {
        UUID s1 = save(linked, tx("t-1", NOV_20, "-6.00", "Starbucks #1", null));
        UUID s2 = save(linked, tx("t-2", DEC_4, "-6.00", "STARBUCKS", null));
        UUID handSet = save(linked, tx("t-3", DEC_4, "-6.00", "Starbucks", null));
        UUID other = save(linked, tx("t-4", DEC_4, "-6.00", "Philz", null));
        service.categorize(household, Set.of(s1, s2, handSet, other));
        setByHand(handSet, "food.restaurants");
        rules.saveUserRule(household, "STARBUCKS", categoryId("food.groceries"));

        Set<YearMonth> months = service.applyNewRule(household, "STARBUCKS");

        assertThat(categoryOf(s1)).isEqualTo("food.groceries/user_rule");
        assertThat(categoryOf(s2)).isEqualTo("food.groceries/user_rule");
        assertThat(categoryOf(handSet)).isEqualTo("food.restaurants/user");
        assertThat(categoryOf(other)).isEqualTo("uncategorized/none");
        assertThat(months)
                .containsExactlyInAnyOrder(YearMonth.of(2026, 11), YearMonth.of(2026, 12));
    }

    @Test
    void rowWithoutAKeyIsNotMatched() {
        // Documents that MerchantKeyBackfill must run before a rule can find old rows.
        UUID id = save(linked, tx("t-1", DEC_4, "-6.00", "Zzyzx", null));
        service.categorize(household, Set.of(id));
        jdbc.sql("update transactions set merchant_key = null where id = :id")
                .param("id", id)
                .update();
        rules.saveUserRule(household, "ZZYZX", categoryId("food.groceries"));

        service.applyNewRule(household, "ZZYZX");

        assertThat(categoryOf(id)).isEqualTo("uncategorized/none");
    }

    private List<String> tagsOf(UUID id) {
        return tags.tagsByTransactions(household, List.of(id)).getOrDefault(id, List.of()).stream()
                .map(TagChip::name)
                .toList();
    }

    @Test
    void syncedRowsGetTheirRulesTagsButKeepTheirCategory() {
        UUID trip = tags.create(household, "Trip", "sky");
        UUID rule = rules.ensureUserRule(household, "CAFE").id();
        tags.addRuleTags(household, rule, List.of(trip));
        UUID coffee = save(linked, tx("t-1", DEC_4, "-4.50", "Cafe", "FOOD_AND_DRINK/COFFEE"));
        UUID other = save(linked, tx("t-2", DEC_4, "-1.00", "Zzyzx", null));

        service.categorize(household, Set.of(coffee, other));

        assertThat(tagsOf(coffee)).containsExactly("Trip");
        assertThat(tagsOf(other)).isEmpty();
        assertThat(categoryOf(coffee)).isEqualTo("food.restaurants/provider");

        // Taken off by hand, it stays off when the bank sends the row again.
        tags.setTransactionTags(household, coffee, Set.of());
        service.categorize(household, Set.of(coffee));
        assertThat(tagsOf(coffee)).isEmpty();
    }

    @Test
    void aCategoryRuleKeepsTheTagsTheMerchantsRuleAdds() {
        UUID trip = tags.create(household, "Trip", "sky");
        tags.addRuleTags(household, rules.ensureUserRule(household, "PHILZ").id(), List.of(trip));
        UUID handSet = save(linked, tx("t-1", DEC_4, "-6.00", "Philz", null));
        service.categorize(household, Set.of(handSet));
        setByHand(handSet, "food.restaurants");
        jdbc.sql("delete from transaction_tags").update();

        rules.saveUserRule(household, "PHILZ", categoryId("food.groceries"));
        service.applyNewRule(household, "PHILZ");

        // Tags go on rows categorized by hand too; their category stays.
        assertThat(tagsOf(handSet)).containsExactly("Trip");
        assertThat(categoryOf(handSet)).isEqualTo("food.restaurants/user");
        // And making a tag rule never clears the category.
        assertThat(rules.ensureUserRule(household, "PHILZ").categoryId())
                .isEqualTo(categoryId("food.groceries"));
    }
}
