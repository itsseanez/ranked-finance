package com.rankedfinance.plan;

import static org.assertj.core.api.Assertions.assertThat;

import com.rankedfinance.TestHousehold;
import com.rankedfinance.TestOwner;
import com.rankedfinance.TestcontainersConfiguration;
import com.rankedfinance.accounts.AccountKind;
import com.rankedfinance.accounts.AccountRepository;
import com.rankedfinance.accounts.NewManualAccount;
import com.rankedfinance.accounts.UpdateReminder;
import com.rankedfinance.ranks.Rank;
import com.rankedfinance.user.UserRepository;
import java.math.BigDecimal;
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
    PlanRepository.class,
    AccountRepository.class,
    UserRepository.class
})
class PlanRepositoryTest {

    @Autowired PlanRepository plan;
    @Autowired AccountRepository accounts;
    @Autowired JdbcClient jdbc;

    UUID owner;
    UUID household;

    @BeforeEach
    void setUp() {
        owner = TestOwner.create(jdbc);
        household = TestOwner.householdOf(jdbc, owner);
        TestHousehold.enter(household);
        // rank_definitions is loaded at app startup, which a slice test doesn't run.
        for (Rank rank : Rank.values()) {
            jdbc.sql(
                            """
                            insert into rank_definitions (key, position, name, grace_days, measure,
                                                          params)
                            values (:key, :position, :key, 1, 'current', '{}'::jsonb)
                            on conflict (key) do nothing
                            """)
                    .param("key", rank.key())
                    .param("position", rank.ordinal())
                    .update();
        }
    }

    private UUID goal(String name, Rank gap) {
        return plan.insertGoal(household, name, new BigDecimal("500.00"), null, null, gap);
    }

    private List<String> names() {
        return plan.goals(household).stream().map(PlanGoal::name).toList();
    }

    @Test
    void goalsComeBackInGapThenPositionOrder() {
        goal("after gold 1", Rank.GOLD);
        goal("after bronze", Rank.BRONZE);
        goal("first", null);
        goal("after gold 2", Rank.GOLD);

        assertThat(names())
                .containsExactly("first", "after bronze", "after gold 1", "after gold 2");
        assertThat(plan.goals(household).get(3).position()).isEqualTo(1);
    }

    @Test
    void movingAGoalRenumbersBothGaps() {
        UUID a = goal("a", Rank.BRONZE);
        goal("b", Rank.BRONZE);
        goal("c", Rank.BRONZE);
        goal("x", Rank.GOLD);

        // Out of bronze (b, c close up) into gold at index 0; index 99 would be clamped.
        assertThat(plan.moveGoal(household, a, Rank.GOLD, 0)).isTrue();

        assertThat(names()).containsExactly("b", "c", "a", "x");
        assertThat(plan.goals(household).stream().map(PlanGoal::position).toList())
                .containsExactly(0, 1, 0, 1);

        plan.moveGoal(household, a, Rank.GOLD, 99);
        assertThat(names()).containsExactly("b", "c", "x", "a");
    }

    @Test
    void deletingTheLinkedAccountKeepsTheGoal() {
        UUID account =
                accounts.insertManual(
                        TestOwner.householdOf(jdbc, owner),
                        owner,
                        new NewManualAccount(
                                "Savings",
                                null,
                                null,
                                AccountKind.CASH,
                                "USD",
                                null,
                                null,
                                UpdateReminder.MONTHLY));
        plan.insertGoal(household, "Trip", new BigDecimal("900.00"), null, account, null);

        accounts.delete(TestOwner.householdOf(jdbc, owner), account);

        assertThat(plan.goals(household))
                .singleElement()
                .satisfies(g -> assertThat(g.accountId()).isNull());
    }

    @Test
    void payoffOrderDefaultsToHighestApr() {
        assertThat(plan.payoffOrder(household)).isEqualTo(PayoffOrder.HIGHEST_APR);

        plan.setPayoffOrder(household, PayoffOrder.SMALLEST_BALANCE);
        assertThat(plan.payoffOrder(household)).isEqualTo(PayoffOrder.SMALLEST_BALANCE);
    }

    @Test
    void routesAreStoredAndCleared() {
        UUID loan =
                accounts.insertManual(
                        TestOwner.householdOf(jdbc, owner),
                        owner,
                        new NewManualAccount(
                                "Car",
                                null,
                                null,
                                AccountKind.DEBT,
                                "USD",
                                new BigDecimal("3.5"),
                                null,
                                UpdateReminder.MONTHLY));
        plan.setRoute(household, loan, LoanRoute.PAY_OFF);
        plan.setRoute(household, loan, LoanRoute.BUILD_COVER);
        assertThat(plan.routes(household)).containsEntry(loan, LoanRoute.BUILD_COVER);

        plan.clearRoute(household, loan);
        assertThat(plan.routes(household)).isEmpty();
    }

    @Test
    void anotherHouseholdsGoalsAreInvisible() {
        UUID mine = goal("mine", null);
        // The plan is the household's: another household reads, moves, and deletes none of it.
        UUID other =
                TestOwner.householdOf(
                        jdbc, TestOwner.createPerson(jdbc, "other@example.com", "Other"));

        assertThat(plan.goals(other)).isEmpty();
        assertThat(plan.goal(other, mine)).isEmpty();
        assertThat(plan.deleteGoal(other, mine)).isFalse();
        assertThat(plan.moveGoal(other, mine, Rank.GOLD, 0)).isFalse();
        assertThat(plan.goals(household)).hasSize(1);
    }
}
