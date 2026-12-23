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
    UUID household;
    UUID groceries;
    UUID restaurants;

    @BeforeEach
    void setUp() {
        starterData.load();
        owner = TestOwner.create(jdbc);
        household = TestOwner.householdOf(jdbc, owner);
        groceries = categories.findByKey("food.groceries").orElseThrow().id();
        restaurants = categories.findByKey("food.restaurants").orElseThrow().id();
    }

    @Test
    void savingTheSameMerchantTwiceKeepsOneRule() {
        rules.saveUserRule(household, owner, "BLUE BOTTLE", groceries);
        CategoryRule second = rules.saveUserRule(household, owner, "BLUE BOTTLE", restaurants);

        List<CategoryRule> saved = rules.householdRules(household);
        assertThat(saved).hasSize(1);
        assertThat(saved.get(0).categoryId()).isEqualTo(restaurants);
        assertThat(saved.get(0)).isEqualTo(second);
        assertThat(second.match()).isEqualTo(CategoryRule.Match.EXACT);
        assertThat(second.priority()).isZero();
        assertThat(second.householdIdOrNull()).isEqualTo(household);
    }

    @Test
    void aRuleIsTheHouseholdsWhoeverMadeIt() {
        UUID member = TestOwner.addMember(jdbc, household, "member@example.com", "Sam");
        rules.saveUserRule(household, owner, "SHELL", groceries);

        // Another member changing the same merchant replaces the household's one rule.
        rules.saveUserRule(household, member, "SHELL", restaurants);

        assertThat(rules.householdRules(household))
                .singleElement()
                .satisfies(r -> assertThat(r.categoryId()).isEqualTo(restaurants));
    }

    @Test
    void householdRulesAreScopedToTheirHousehold() {
        UUID other =
                TestOwner.householdOf(
                        jdbc, TestOwner.createPerson(jdbc, "other@example.com", "Other"));
        rules.saveUserRule(household, owner, "SHELL", groceries);

        assertThat(rules.householdRules(household))
                .extracting(CategoryRule::pattern)
                .containsExactly("SHELL");
        assertThat(rules.householdRules(other)).isEmpty();
        assertThat(rules.starterRules()).isNotEmpty().allMatch(r -> r.householdIdOrNull() == null);
    }
}
