package com.rankedfinance.plan;

import static org.assertj.core.api.Assertions.assertThat;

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

    @BeforeEach
    void setUp() {
        owner = TestOwner.create(jdbc);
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
        return plan.insertGoal(owner, name, new BigDecimal("500.00"), null, null, gap);
    }

    private List<String> names() {
        return plan.goals(owner).stream().map(PlanGoal::name).toList();
    }

    @Test
    void goalsComeBackInGapThenPositionOrder() {
        goal("after gold 1", Rank.GOLD);
        goal("after bronze", Rank.BRONZE);
        goal("first", null);
        goal("after gold 2", Rank.GOLD);

        assertThat(names())
                .containsExactly("first", "after bronze", "after gold 1", "after gold 2");
        assertThat(plan.goals(owner).get(3).position()).isEqualTo(1);
    }

    @Test
    void movingAGoalRenumbersBothGaps() {
        UUID a = goal("a", Rank.BRONZE);
        goal("b", Rank.BRONZE);
        goal("c", Rank.BRONZE);
        goal("x", Rank.GOLD);

        // Out of bronze (b, c close up) into gold at index 0; index 99 would be clamped.
        assertThat(plan.moveGoal(owner, a, Rank.GOLD, 0)).isTrue();

        assertThat(names()).containsExactly("b", "c", "a", "x");
        assertThat(plan.goals(owner).stream().map(PlanGoal::position).toList())
                .containsExactly(0, 1, 0, 1);

        plan.moveGoal(owner, a, Rank.GOLD, 99);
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
        plan.insertGoal(owner, "Trip", new BigDecimal("900.00"), null, account, null);

        accounts.delete(TestOwner.householdOf(jdbc, owner), account);

        assertThat(plan.goals(owner))
                .singleElement()
                .satisfies(g -> assertThat(g.accountId()).isNull());
    }

    @Test
    void payoffOrderDefaultsToHighestApr() {
        assertThat(plan.payoffOrder(owner)).isEqualTo(PayoffOrder.HIGHEST_APR);

        plan.setPayoffOrder(owner, PayoffOrder.SMALLEST_BALANCE);
        assertThat(plan.payoffOrder(owner)).isEqualTo(PayoffOrder.SMALLEST_BALANCE);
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
        plan.setRoute(owner, loan, LoanRoute.PAY_OFF);
        plan.setRoute(owner, loan, LoanRoute.BUILD_COVER);
        assertThat(plan.routes(owner)).containsEntry(loan, LoanRoute.BUILD_COVER);

        plan.clearRoute(owner, loan);
        assertThat(plan.routes(owner)).isEmpty();
    }

    @Test
    void anotherUsersGoalsAreInvisible() {
        UUID mine = goal("mine", null);
        // v1 allows one user row, so "another user" is just a different id: every query is scoped.
        UUID other = UUID.randomUUID();

        assertThat(plan.goals(other)).isEmpty();
        assertThat(plan.goal(other, mine)).isEmpty();
        assertThat(plan.deleteGoal(other, mine)).isFalse();
        assertThat(plan.moveGoal(other, mine, Rank.GOLD, 0)).isFalse();
        assertThat(plan.goals(owner)).hasSize(1);
    }
}
