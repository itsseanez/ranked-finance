package com.rankedfinance.categories;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.InputStream;
import java.util.HashSet;
import java.util.Set;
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
