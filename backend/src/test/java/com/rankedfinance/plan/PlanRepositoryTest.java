package com.rankedfinance.plan;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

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
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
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

    // --- life events ---

    private static PlanGoal.Details event(String amount, String change, LocalDate retiredOn) {
        return new PlanGoal.Details(
                "Move out",
                new BigDecimal(amount),
                LocalDate.of(2027, 6, 1),
                null,
                LifeEventPreset.MOVE_OUT,
                new BigDecimal(change),
                retiredOn);
    }

    @Test
    void aPlainGoalHasNoEventFields() {
        goal("Trip", null);

        PlanGoal trip = plan.goals(household).getFirst();
        assertThat(trip.eventPreset()).isNull();
        assertThat(trip.monthlyCostChange()).isEqualTo("0.00");
        assertThat(trip.costChangeRetiredOn()).isNull();
    }

    @Test
    void anEventsFieldsAreStoredReadAndReplaced() {
        LocalDate retired = LocalDate.of(2027, 7, 4);
        UUID id = plan.insertGoal(household, event("4000.00", "1200.50", null), Rank.GOLD);

        assertThat(plan.goal(household, id))
                .contains(
                        new PlanGoal(
                                id,
                                "Move out",
                                new BigDecimal("4000.00"),
                                LocalDate.of(2027, 6, 1),
                                null,
                                Rank.GOLD,
                                0,
                                LifeEventPreset.MOVE_OUT,
                                new BigDecimal("1200.50"),
                                null));

        assertThat(plan.updateGoal(household, id, event("0.00", "-900.00", retired))).isTrue();
        PlanGoal ended = plan.goals(household).getFirst();
        assertThat(ended.targetAmount()).isEqualTo("0.00");
        assertThat(ended.monthlyCostChange()).isEqualTo("-900.00");
        assertThat(ended.costChangeRetiredOn()).isEqualTo(retired);
        assertThat(ended.afterRank()).isEqualTo(Rank.GOLD);
    }

    @Test
    void everyPresetIsAllowed() {
        for (LifeEventPreset preset : LifeEventPreset.values()) {
            plan.insertGoal(
                    household,
                    new PlanGoal.Details(
                            preset.key(),
                            BigDecimal.TEN,
                            null,
                            null,
                            preset,
                            BigDecimal.ZERO,
                            null),
                    null);
        }
        assertThat(plan.goals(household))
                .extracting(PlanGoal::eventPreset)
                .containsExactly(LifeEventPreset.values());
    }

    // A failed insert ends the test's transaction, so each is a run of its own.
    @ParameterizedTest
    @CsvSource({
        "plan_goals_target_amount_nonnegative, -0.01, 5.00, 2027-06-01, custom",
        "plan_goals_has_effect, 0.00, 0.00, 2027-06-01, custom",
        "plan_goals_cost_change_needs_date, 5.00, -5.00, , custom",
        "plan_goals_event_preset_check, 5.00, 0.00, , moving"
    })
    void theDatabaseRefusesAnEventThatMakesNoSense(
            String constraint,
            BigDecimal amount,
            BigDecimal change,
            LocalDate date,
            String preset) {
        assertThatThrownBy(
                        () ->
                                jdbc.sql(
                                                """
                                                insert into plan_goals (id, household_id, name,
                                                  target_amount, target_date, position,
                                                  event_preset, monthly_cost_change)
                                                values (gen_random_uuid(), :household, 'x', :amount,
                                                  :date, 0, :preset, :change)
                                                """)
                                        .param("household", household)
                                        .param("amount", amount)
                                        .param("date", date)
                                        .param("preset", preset)
                                        .param("change", change)
                                        .update())
                .hasMessageContaining(constraint);
    }

    @Test
    void anotherHouseholdCantChangeAnEvent() {
        UUID mine = plan.insertGoal(household, event("0.00", "100.00", null), null);
        UUID other =
                TestOwner.householdOf(
                        jdbc, TestOwner.createPerson(jdbc, "other@example.com", "Other"));

        assertThat(plan.updateGoal(other, mine, event("0.00", "999.00", null))).isFalse();
        assertThat(plan.goals(household).getFirst().monthlyCostChange()).isEqualTo("100.00");
    }
}
