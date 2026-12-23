package com.rankedfinance.categories;

import static org.assertj.core.api.Assertions.assertThat;

import com.rankedfinance.TestOwner;
import com.rankedfinance.TestcontainersConfiguration;
import com.rankedfinance.user.UserRepository;
import java.util.List;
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
    TestcontainersConfiguration.class,
    CategoryRepository.class,
    CategoryRuleRepository.class,
    StarterData.class,
    UserRepository.class
})
class CategoryRuleRepositoryTest {

    @Autowired CategoryRuleRepository rules;
    @Autowired CategoryRepository categories;
    @Autowired StarterData starterData;
    @Autowired JdbcClient jdbc;

    UUID owner;
    UUID groceries;
    UUID restaurants;

    @BeforeEach
    void setUp() {
        starterData.load();
        owner = TestOwner.create(jdbc);
        groceries = categories.findByKey("food.groceries").orElseThrow().id();
        restaurants = categories.findByKey("food.restaurants").orElseThrow().id();
    }

    @Test
    void savingTheSameMerchantTwiceKeepsOneRule() {
        rules.saveUserRule(owner, "BLUE BOTTLE", groceries);
        CategoryRule second = rules.saveUserRule(owner, "BLUE BOTTLE", restaurants);

        List<CategoryRule> saved = rules.userRules(owner);
        assertThat(saved).hasSize(1);
        assertThat(saved.get(0).categoryId()).isEqualTo(restaurants);
        assertThat(saved.get(0)).isEqualTo(second);
        assertThat(second.match()).isEqualTo(CategoryRule.Match.EXACT);
        assertThat(second.priority()).isZero();
        assertThat(second.userIdOrNull()).isEqualTo(owner);
    }

    // The install allows one user (V2), so a second user can't be inserted; another id sees
    // nothing.
    @Test
    void userRulesAreScopedToTheirUser() {
        rules.saveUserRule(owner, "SHELL", groceries);

        assertThat(rules.userRules(owner))
                .extracting(CategoryRule::pattern)
                .containsExactly("SHELL");
        assertThat(rules.userRules(UUID.randomUUID())).isEmpty();
        assertThat(rules.starterRules()).isNotEmpty().allMatch(r -> r.userIdOrNull() == null);
    }
}
