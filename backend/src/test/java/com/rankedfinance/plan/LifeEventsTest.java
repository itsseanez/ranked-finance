package com.rankedfinance.plan;

import static com.rankedfinance.plan.PlanInputsBuilder.TODAY;
import static com.rankedfinance.plan.PlanInputsBuilder.planFor;
import static com.rankedfinance.plan.PlanRoutes.d;
import static com.rankedfinance.ranks.RankFactsBuilder.aGoldPerson;
import static com.rankedfinance.ranks.RankFactsBuilder.aSilverPerson;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.rankedfinance.plan.LifeEvents.CostChange;
import com.rankedfinance.plan.LifeEvents.GoldAfterEvent;
import com.rankedfinance.ranks.RankToday;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;

class LifeEventsTest {

    private static final LocalDate JUNE_EVENT = LocalDate.of(2026, 6, 20);

    private static PlanGoal event(String name, String amount, LocalDate date, String change) {
        return event(UUID.randomUUID(), name, amount, date, change, null);
    }

    private static PlanGoal event(
            UUID id, String name, String amount, LocalDate date, String change, LocalDate retired) {
        return new PlanGoal(
                id,
                name,
                d(amount),
                date,
                null,
                null,
                0,
                LifeEventPreset.CUSTOM,
                d(change),
                retired);
    }

    private static UUID id(int n) {
        return new UUID(0, n);
    }

    // --- presets ---

    @ParameterizedTest
    @EnumSource(LifeEventPreset.class)
    void aPresetReadsItsOwnKey(LifeEventPreset preset) {
        assertThat(LifeEventPreset.of(preset.key())).isEqualTo(preset);
    }

    @Test
    void onlyExactPresetKeysAreRead() {
        assertThat(LifeEventPreset.MOVE_OUT.key()).isEqualTo("move_out");
        for (String key : new String[] {null, "", "MOVE_OUT", "moving"}) {
            assertThatThrownBy(() -> LifeEventPreset.of(key))
                    .isInstanceOf(IllegalArgumentException.class);
        }
    }

    // --- one goal's cost change ---

    @Test
    void aPlainGoalChangesNothing() {
        PlanGoal goal = new PlanGoal(id(1), "Trip", d("900.00"), JUNE_EVENT, null, null, 0);

        assertThat(goal.eventPreset()).isNull();
        assertThat(goal.monthlyCostChange()).isEqualTo("0.00");
        assertThat(goal.hasCostChange()).isFalse();
        assertThat(goal.isPureCostChange()).isFalse();
        assertThat(goal.costChangeAutoRetiresOn()).isNull();
        assertThat(goal.isCostChangeRetired(LocalDate.of(2027, 1, 1))).isFalse();
        assertThat(goal.isCostChangeActive(JUNE_EVENT)).isFalse();
        assertThat(goal.costChangeState(JUNE_EVENT)).isNull();
    }

    @Test
    void onlyAnEventWithNothingToSaveIsPure() {
        assertThat(event("Daycare", "0.00", JUNE_EVENT, "-900.00").isPureCostChange()).isTrue();
        assertThat(event("Move", "0.01", JUNE_EVENT, "900.00").isPureCostChange()).isFalse();
    }

    // Two whole months of real spending after the event's month: July and August.
    @ParameterizedTest
    @CsvSource({
        "2026-06-19, upcoming",
        "2026-06-20, active",
        "2026-06-21, active",
        "2026-08-31, active",
        "2026-09-01, retired",
        "2027-02-01, retired"
    })
    void theEstimateGivesWayToRealSpending(LocalDate today, String state) {
        PlanGoal goal = event("Move", "0.00", JUNE_EVENT, "900.00");

        assertThat(goal.costChangeAutoRetiresOn()).isEqualTo(LocalDate.of(2026, 9, 1));
        assertThat(goal.costChangeState(today)).isEqualTo(state);
        assertThat(goal.isCostChangeRetired(today)).isEqualTo(state.equals("retired"));
        assertThat(goal.isCostChangeActive(today)).isEqualTo(!state.equals("retired"));
    }

    @Test
    void theYearTurnsOver() {
        assertThat(
                        event("Move", "0.00", LocalDate.of(2026, 11, 30), "900.00")
                                .costChangeAutoRetiresOn())
                .isEqualTo(LocalDate.of(2027, 2, 1));
    }

    @Test
    void markingItDoneRetiresItAtOnce() {
        PlanGoal goal = event(id(1), "Move", "0.00", JUNE_EVENT, "900.00", JUNE_EVENT.minusDays(9));

        assertThat(goal.costChangeState(JUNE_EVENT.minusDays(1))).isEqualTo("retired");
        assertThat(goal.isCostChangeActive(JUNE_EVENT)).isFalse();
    }

    // --- the plan's months ---

    // The plan's month 1 is Dec 11 to Jan 11, month 2 is Jan 11 to Feb 11.
    @ParameterizedTest
    @CsvSource({
        "2026-10-01, 1",
        "2026-12-11, 1",
        "2027-01-10, 1",
        "2027-01-11, 2",
        "2027-02-10, 2",
        "2027-06-11, 7"
    })
    void aChangeStartsInTheMonthAfterItsDate(LocalDate date, int startMonth) {
        PlanGoal goal = event("Move", "500.00", date, "900.00");

        assertThat(LifeEvents.activeCostChanges(List.of(goal), TODAY))
                .containsExactly(
                        new CostChange(
                                goal.id().toString(), "Move", date, d("900.00"), startMonth));
    }

    @Test
    void onlyChangesThatStillCountAreListedEarliestFirst() {
        LocalDate march = LocalDate.of(2027, 3, 20);
        PlanGoal later = event(id(1), "Later", "0.00", march.plusDays(1), "1.00", null);
        PlanGoal secondId = event(id(3), "B", "0.00", march, "2.00", null);
        PlanGoal firstId = event(id(2), "A", "0.00", march, "3.00", null);
        PlanGoal soon = event(id(4), "Soon", "10.00", TODAY.plusDays(1), "-4.00", null);
        PlanGoal old = event("Old", "0.00", JUNE_EVENT, "5.00");
        PlanGoal doneByHand = event(id(5), "Done", "0.00", march, "6.00", TODAY);
        PlanGoal plain = new PlanGoal(id(6), "Trip", d("900.00"), march, null, null, 0);

        assertThat(
                        LifeEvents.activeCostChanges(
                                List.of(later, secondId, old, firstId, doneByHand, plain, soon),
                                TODAY))
                .extracting(CostChange::name)
                .containsExactly("Soon", "A", "B", "Later");
    }

    @Test
    void changesAddUpAsTheyStart() {
        List<CostChange> changes =
                LifeEvents.activeCostChanges(
                        List.of(
                                event("Rent", "0.00", TODAY, "900.00"),
                                event("Daycare", "0.00", TODAY.plusMonths(2), "-1200.50")),
                        TODAY);

        assertThat(LifeEvents.deltaIn(changes, 1)).isEqualByComparingTo("900.00");
        assertThat(LifeEvents.deltaIn(changes, 2)).isEqualByComparingTo("900.00");
        assertThat(LifeEvents.deltaIn(changes, 3)).isEqualByComparingTo("-300.50");
        assertThat(LifeEvents.deltaIn(List.of(), 3)).isZero();
    }

    // --- Gold after the event ---

    @Test
    void goldCountsEveryChangeAndNamesTheFirst() {
        // 3,000.00 a month now; 1,200.00 more and 200.50 less make 3,999.50, times three.
        RankToday today = planFor(aGoldPerson()).today();
        PlanGoal move = event(id(9), "Move out", "4000.00", TODAY.plusMonths(3), "1200.00", null);
        PlanGoal gym = event(id(1), "Gym ends", "0.00", TODAY.plusMonths(4), "-200.50", null);

        assertThat(LifeEvents.goldAfterEvent(List.of(gym, move), today))
                .contains(new GoldAfterEvent(d("11998.50"), "Move out", TODAY.plusMonths(3), 2));
    }

    @Test
    void theSameDateGoesByIdNotByOrder() {
        RankToday today = planFor(aGoldPerson()).today();
        PlanGoal a = event(id(1), "A", "0.00", TODAY, "100.00", null);
        PlanGoal b = event(id(2), "B", "0.00", TODAY, "100.00", null);

        for (List<PlanGoal> goals : List.of(List.of(a, b), List.of(b, a))) {
            assertThat(LifeEvents.goldAfterEvent(goals, today).orElseThrow().eventName())
                    .isEqualTo("A");
        }
    }

    @Test
    void goldNeverGoesBelowZero() {
        RankToday today = planFor(aGoldPerson()).today();

        assertThat(
                        LifeEvents.goldAfterEvent(
                                        List.of(event("All", "0.00", TODAY, "-9000.00")), today)
                                .orElseThrow()
                                .target())
                .isEqualTo("0.00");
    }

    @Test
    void goldHasNoSecondTargetWhenNothingWouldMoveIt() {
        RankToday gold = planFor(aGoldPerson()).today();
        PlanGoal up = event("Up", "0.00", TODAY, "100.00");
        PlanGoal down = event("Down", "0.00", TODAY.plusMonths(1), "-100.00");
        PlanGoal old = event("Old", "0.00", JUNE_EVENT, "500.00");

        assertThat(LifeEvents.goldAfterEvent(List.of(), gold)).isEmpty();
        assertThat(LifeEvents.goldAfterEvent(List.of(old), gold)).isEmpty();
        assertThat(LifeEvents.goldAfterEvent(List.of(up, down), gold)).isEmpty();
        // Unknown spending: there is no target to move.
        assertThat(LifeEvents.goldAfterEvent(List.of(up), planFor(aSilverPerson()).today()))
                .isEmpty();
    }
}
