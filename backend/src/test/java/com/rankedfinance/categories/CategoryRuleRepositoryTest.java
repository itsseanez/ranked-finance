package com.rankedfinance.categories;

import static org.assertj.core.api.Assertions.assertThat;

import com.rankedfinance.TestHousehold;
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
        TestHousehold.enter(household);
        groceries = categories.findByKey("food.groceries").orElseThrow().id();
        restaurants = categories.findByKey("food.restaurants").orElseThrow().id();
    }

    @Test
    void savingTheSameMerchantTwiceKeepsOneRule() {
        rules.saveUserRule(household, "BLUE BOTTLE", groceries);
        CategoryRule second = rules.saveUserRule(household, "BLUE BOTTLE", restaurants);

        List<CategoryRule> saved = rules.householdRules(household);
        assertThat(saved).hasSize(1);
        assertThat(saved.get(0).categoryId()).isEqualTo(restaurants);
        assertThat(saved.get(0)).isEqualTo(second);
        assertThat(second.match()).isEqualTo(CategoryRule.Match.EXACT);
        assertThat(second.priority()).isZero();
        assertThat(second.householdIdOrNull()).isEqualTo(household);
    }

    // A person in two households keeps a rule per household: the key is the household's, not
    // theirs.
    @Test
    void onePersonSavesTheSameMerchantRuleInTwoHouseholds() {
        UUID second = new com.rankedfinance.user.HouseholdRepository(jdbc).create("Two", "USD");
        new com.rankedfinance.user.MembershipRepository(jdbc)
                .add(second, owner, com.rankedfinance.user.Role.ADMIN);

        rules.saveUserRule(household, "BLUE BOTTLE", groceries);
        TestHousehold.run(second, () -> rules.saveUserRule(second, "BLUE BOTTLE", restaurants));

        assertThat(rules.householdRules(household))
                .singleElement()
                .satisfies(r -> assertThat(r.categoryId()).isEqualTo(groceries));
        assertThat(TestHousehold.call(second, () -> rules.householdRules(second)))
                .singleElement()
                .satisfies(r -> assertThat(r.categoryId()).isEqualTo(restaurants));
    }

    @Test
    void aHouseholdRuleMayShareAStarterRulesPattern() {
        String starter =
                jdbc.sql("select pattern from category_rules where household_id is null limit 1")
                        .query(String.class)
                        .single();

        rules.saveUserRule(household, starter, groceries);

        assertThat(rules.householdRules(household)).singleElement();
        assertThat(
                        jdbc.sql(
                                        """
                                        select count(*) from category_rules
                                        where pattern = :p and household_id is null
                                        """)
                                .param("p", starter)
                                .query(Integer.class)
                                .single())
                .isEqualTo(1);
    }

    @Test
    void householdRulesAreScopedToTheirHousehold() {
        UUID other =
                TestOwner.householdOf(
                        jdbc, TestOwner.createPerson(jdbc, "other@example.com", "Other"));
        rules.saveUserRule(household, "SHELL", groceries);

        assertThat(rules.householdRules(household))
                .extracting(CategoryRule::pattern)
                .containsExactly("SHELL");
        assertThat(TestHousehold.call(other, () -> rules.householdRules(other))).isEmpty();
        assertThat(rules.starterRules()).isNotEmpty().allMatch(r -> r.householdIdOrNull() == null);
    }
}
