package com.rankedfinance.categories;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.InputStream;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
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
        assertThat(groups).isEqualTo(18L);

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
                                where r.user_id is null and c.id is null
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
