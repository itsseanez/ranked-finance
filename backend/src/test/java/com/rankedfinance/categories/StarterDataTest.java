package com.rankedfinance.categories;

import static org.assertj.core.api.Assertions.assertThat;

import com.rankedfinance.accounts.AccountKind;
import com.rankedfinance.demo.DemoData;
import com.rankedfinance.demo.DemoPersona;
import java.io.InputStream;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@SpringBootTest
@Import(com.rankedfinance.TestcontainersConfiguration.class)
class StarterDataTest {

    @Autowired StarterData starterData;
    @Autowired JdbcClient jdbcClient;
    @Autowired CategoryRepository categories;
    @Autowired CategoryRuleRepository rules;

    // Other test classes truncate every table, so load again rather than rely on startup.
    @BeforeEach
    void load() {
        starterData.load();
    }

    @Test
    void everyCategoryInTheFileIsLoaded() {
        Long groups =
                jdbcClient
                        .sql("select count(*) from categories where parent_id is null")
                        .query(Long.class)
                        .single();
        assertThat(groups).isEqualTo(19L);

        Category groceries = categories.findByKey("food.groceries").orElseThrow();
        Category food = categories.findByKey("food").orElseThrow();
        assertThat(groceries.parentId()).isEqualTo(food.id());
        assertThat(groceries.kind()).isEqualTo(CategoryKind.SPENDING);
        assertThat(categories.findByKey("transfer.card_payment").orElseThrow().kind())
                .isEqualTo(CategoryKind.TRANSFER);
    }

    @Test
    void loadingTwiceChangesNothing() {
        long categoriesBefore = count("categories");
        long rulesBefore = count("category_rules");
        starterData.load();
        starterData.load();
        assertThat(count("categories")).isEqualTo(categoriesBefore);
        assertThat(count("category_rules")).isEqualTo(rulesBefore);
        assertThat(rulesBefore).isGreaterThanOrEqualTo(55L);
    }

    @Test
    void everyStarterRuleNamesAKnownCategory() {
        Long orphans =
                jdbcClient
                        .sql(
                                """
                                select count(*) from category_rules r
                                left join categories c on c.id = r.category_id
                                where r.household_id is null and c.id is null
                                """)
                        .query(Long.class)
                        .single();
        assertThat(orphans).isZero();

        Set<String> known = keys();
        JsonNode rules = read("starter-rules.json");
        for (JsonNode rule : rules) {
            assertThat(known).contains(rule.get("category").asString());
        }
    }

    @Test
    void everyProviderMapTargetIsAKnownCategory() {
        Set<String> known = keys();
        JsonNode plaid = read("provider-map.json").get("plaid");
        for (String section : new String[] {"defaults", "overrides"}) {
            for (JsonNode target : plaid.get(section)) {
                assertThat(known).contains(target.asString());
            }
        }
    }

    @Test
    void merchantBeatsGenericAutopay() {
        Categorizer categorizer =
                new Categorizer(
                        categories.findAll(), rules.starterRules(), ProviderCategoryMap.load());

        assertThat(keyFor(categorizer, "GEICO AUTOPAY")).isEqualTo("insurance.auto");
        assertThat(keyFor(categorizer, "COMCAST AUTOPAY"))
                .isEqualTo(keyFor(categorizer, "COMCAST"));
        assertThat(keyFor(categorizer, "VERIZON CARD PAYMENT"))
                .isEqualTo(keyFor(categorizer, "VERIZON"));
        assertThat(keyFor(categorizer, "BANK CREDIT CARD AUTOPAY"))
                .isEqualTo("transfer.card_payment");
    }

    @Test
    void starterPatternsStillMatchCommonSpellings() {
        Categorizer categorizer =
                new Categorizer(
                        categories.findAll(), rules.starterRules(), ProviderCategoryMap.load());

        assertThat(keyFor(categorizer, "ACME DIRECT DEPOSIT")).isEqualTo("income.paycheck");
        assertThat(keyFor(categorizer, "ACME DIRECT DEP")).isEqualTo("income.paycheck");
        assertThat(keyFor(categorizer, "MCDONALDS")).isEqualTo("food.restaurants");
        assertThat(keyFor(categorizer, "MCDONALD'S")).isEqualTo("food.restaurants");
        assertThat(keyFor(categorizer, "TRADER JOES")).isEqualTo("food.groceries");
        assertThat(keyFor(categorizer, "BACON EDDIE'S")).isEqualTo("uncategorized");
        assertThat(keyFor(categorizer, "EXXONMOBIL 4521")).isEqualTo(keyFor(categorizer, "EXXON"));
        assertThat(keyFor(categorizer, "CON EDISON BILL PAY")).isEqualTo("utilities.electric_gas");
    }

    @Test
    void cashAndPaymentsToPeopleCountAsSpending() {
        Categorizer categorizer =
                new Categorizer(
                        categories.findAll(), rules.starterRules(), ProviderCategoryMap.load());

        assertThat(keyFor(categorizer, "ATM WITHDRAWAL 1234 MAIN ST")).isEqualTo("cash.atm");
        assertThat(keyFor(categorizer, "ATM WD 0042")).isEqualTo("cash.atm");
        assertThat(keyFor(categorizer, "CASH WITHDRAWAL")).isEqualTo("cash.atm");
        assertThat(keyFor(categorizer, "ZELLE TO JORDAN LEE")).isEqualTo("cash.people");
        assertThat(keyFor(categorizer, "VENMO PAYMENT 1029384")).isEqualTo("cash.people");
        assertThat(keyFor(categorizer, "CASH APP*ALEX")).isEqualTo("cash.people");
        assertThat(categories.findByKey("cash.atm").orElseThrow().kind())
                .isEqualTo(CategoryKind.SPENDING);
        assertThat(categories.findByKey("cash.people").orElseThrow().kind())
                .isEqualTo(CategoryKind.SPENDING);
    }

    @Test
    void transfersBetweenYourOwnAccountsAreTransfers() {
        Categorizer categorizer =
                new Categorizer(
                        categories.findAll(), rules.starterRules(), ProviderCategoryMap.load());

        // Unconfirmed transfers from sources with no provider category (hand entry, SimpleFIN,
        // files) land in Transfers, so they never count as spending while they wait for a match.
        assertThat(keyFor(categorizer, "TRANSFER TO SAVINGS"))
                .isEqualTo("transfer.between_accounts");
        assertThat(keyFor(categorizer, "TRANSFER FROM CHECKING"))
                .isEqualTo("transfer.between_accounts");
        assertThat(keyFor(categorizer, "ONLINE TRANSFER TO HIGH YIELD"))
                .isEqualTo("transfer.between_accounts");
        assertThat(keyFor(categorizer, "ONLINE TRANSFER FROM CHECKING 4821"))
                .isEqualTo("transfer.between_accounts");
        assertThat(keyFor(categorizer, "BALANCE TRANSFER TO HARBOR"))
                .isEqualTo("transfer.between_accounts");
        // A merchant named in the same description still wins over the generic transfer rule.
        assertThat(keyFor(categorizer, "ZELLE TRANSFER TO JORDAN LEE")).isEqualTo("cash.people");
    }

    @Test
    void interestEarnedIsIncome() {
        Categorizer categorizer =
                new Categorizer(
                        categories.findAll(), rules.starterRules(), ProviderCategoryMap.load());

        // Plaid labels some interest deposits as a generic transfer in; the rule runs first.
        assertThat(keyFor(categorizer, "INTRST PYMNT")).isEqualTo("income.interest");
        assertThat(keyFor(categorizer, "INTEREST EARNED")).isEqualTo("income.interest");
        // Interest you're charged is never income.
        assertThat(keyFor(categorizer, "INTEREST CHARGE ON PURCHASES"))
                .isNotEqualTo("income.interest");
    }

    @Test
    void rentIsHousing() {
        Categorizer categorizer =
                new Categorizer(
                        categories.findAll(), rules.starterRules(), ProviderCategoryMap.load());

        assertThat(keyFor(categorizer, "MAPLE STREET APARTMENTS RENT")).isEqualTo("housing.rent");
        assertThat(keyFor(categorizer, "OAK PARK APTS")).isEqualTo("housing.rent");
        assertThat(keyFor(categorizer, "RENT PAYMENT")).isEqualTo("housing.rent");
        // "RENT" alone is too broad: a car rental is not rent.
        assertThat(keyFor(categorizer, "ENTERPRISE RENT-A-CAR")).isNotEqualTo("housing.rent");
    }

    /**
     * Every merchant the demo person spends with or earns from lands in a real category, so the
     * full-size demo's Review list holds only the rows the persona leaves uncategorized on purpose.
     */
    @Test
    void everyDemoMerchantGetsACategory() {
        // The closing-funds wire has no starter rule on purpose (DemoPersona's doc).
        Set<String> deliberatelyUncategorized = Set.of("WIRE OUT CLOSING FUNDS");
        Categorizer categorizer =
                new Categorizer(
                        categories.findAll(), rules.starterRules(), ProviderCategoryMap.load());
        DemoData demo = DemoPersona.generate(42, java.time.LocalDate.of(2026, 6, 15), 10);
        Map<String, AccountKind> kindByAccount = new HashMap<>();
        demo.accounts().forEach(a -> kindByAccount.put(a.key(), a.kind()));
        UUID uncategorized = categories.uncategorized().id();

        Set<String> fallThrough = new TreeSet<>();
        for (DemoData.Transaction t : demo.transactions()) {
            var facts =
                    new Categorizer.TransactionFacts(
                            t.merchant(),
                            t.description(),
                            t.amount(),
                            "plaid",
                            null,
                            kindByAccount.get(t.accountKey()),
                            CategorySource.NONE,
                            null);
            if (categorizer.categorize(facts, List.of()).categoryId().equals(uncategorized)) {
                fallThrough.add(MerchantKey.of(t.merchant(), t.description()));
            }
        }
        assertThat(fallThrough).containsExactlyInAnyOrderElementsOf(deliberatelyUncategorized);
    }

    private String keyFor(Categorizer categorizer, String merchant) {
        var facts =
                new Categorizer.TransactionFacts(
                        merchant,
                        merchant,
                        new java.math.BigDecimal("-80.00"),
                        "plaid",
                        null,
                        com.rankedfinance.accounts.AccountKind.CASH,
                        CategorySource.NONE,
                        null);
        UUID id = categorizer.categorize(facts, List.of()).categoryId();
        return categories.findAll().stream()
                .filter(c -> c.id().equals(id))
                .findFirst()
                .orElseThrow()
                .key();
    }

    private long count(String table) {
        return jdbcClient.sql("select count(*) from " + table).query(Long.class).single();
    }

    private Set<String> keys() {
        return new HashSet<>(
                jdbcClient.sql("select key from categories").query(String.class).list());
    }

    private JsonNode read(String name) {
        try (InputStream in = getClass().getResourceAsStream("/categories/" + name)) {
            return JsonMapper.builder().build().readTree(in);
        } catch (java.io.IOException e) {
            throw new IllegalStateException(e);
        }
    }
}
