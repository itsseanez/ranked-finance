package com.rankedfinance.plan;

import static com.rankedfinance.plan.IncomeSourceBuilder.source;
import static com.rankedfinance.plan.PlanRoutes.change;
import static com.rankedfinance.plan.PlanRoutes.d;
import static com.rankedfinance.plan.PlanRoutes.free;
import static com.rankedfinance.plan.PlanRoutes.fund;
import static com.rankedfinance.plan.PlanRoutes.gap;
import static com.rankedfinance.plan.PlanRoutes.goal;
import static com.rankedfinance.plan.PlanRoutes.layout;
import static com.rankedfinance.plan.PlanRoutes.metThrough;
import static com.rankedfinance.plan.PlanRoutes.pureCostChange;
import static com.rankedfinance.plan.PlanRoutes.section;
import static com.rankedfinance.plan.PlanRoutes.unknownFree;
import static org.assertj.core.api.Assertions.assertThat;

import com.rankedfinance.plan.PlanWaterfall.WaterfallInputs;
import com.rankedfinance.plan.WorkMore.Scenario;
import com.rankedfinance.plan.WorkMore.TargetDate;
import com.rankedfinance.ranks.ProjectionOutcome;
import com.rankedfinance.ranks.Rank;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class WorkMoreCalculatorTest {

    static final LocalDate TODAY = LocalDate.of(2026, 12, 11);

    static final PlanLayout TO_GOLD =
            layout(section(Rank.GOLD, fund(Rank.GOLD, "0.00", "6000.00")));

    /** A shift pays 100.00, so one more a week adds 400.00 a month. */
    static final IncomeSource BAR =
            source().name("Bar").pays(IncomeType.TIPS, PaySchedule.WEEKLY, "500.00").build();

    private static Optional<WorkMore> workMore(
            List<IncomeSource> sources, PlanLayout layout, Rank metThrough, WaterfallInputs in) {
        return WorkMoreCalculator.calculate(sources, layout, metThrough(metThrough), in, TODAY);
    }

    private static TargetDate on(LocalDate date, Integer daysSooner, Integer monthsSooner) {
        return new TargetDate(ProjectionOutcome.PROJECTED, date, daysSooner, monthsSooner);
    }

    @Test
    void eachExtraShiftAWeekHasItsOwnDates() {
        WorkMore result =
                workMore(List.of(BAR), TO_GOLD, Rank.SILVER, free("1000.00")).orElseThrow();

        assertThat(result.sourceId()).isEqualTo(BAR.id());
        assertThat(result.sourceName()).isEqualTo("Bar");
        assertThat(result.sourceType()).isEqualTo(IncomeType.TIPS);
        assertThat(result.shiftPay()).isEqualTo(d("100.00"));
        assertThat(result.estimated()).isTrue();
        assertThat(result.stepId()).isEqualTo("gold:save_emergency_fund");
        assertThat(result.rank()).isEqualTo(Rank.GOLD);
        // 6,000 at 1,000 a month is 6 months: Jun 11. The same dates the Plan page shows.
        assertThat(result.baselineStep()).isEqualTo(on(TODAY.plusMonths(6), null, null));
        assertThat(result.baselineRank()).isEqualTo(on(TODAY.plusMonths(6), null, null));

        // 1,400 a month: 5 months. 1,800: 4 months. 2,200: 3 months.
        assertThat(result.scenarios())
                .containsExactly(
                        scenario(1, "400.00", on(LocalDate.of(2027, 5, 11), 31, 1)),
                        scenario(2, "800.00", on(LocalDate.of(2027, 4, 11), 61, 2)),
                        scenario(3, "1200.00", on(LocalDate.of(2027, 3, 11), 92, 3)));
    }

    private static Scenario scenario(int shifts, String added, TargetDate both) {
        return new Scenario(shifts, d(added), both, both);
    }

    @Test
    void theNextRankCanBeFurtherThanTheFirstStep() {
        PlanLayout layout =
                layout(
                        gap(Rank.SILVER, goal("trip", "1000.00")),
                        section(Rank.GOLD, fund(Rank.GOLD, "0.00", "6000.00")));

        WorkMore result =
                workMore(List.of(BAR), layout, Rank.SILVER, free("1000.00")).orElseThrow();

        assertThat(result.stepId()).isEqualTo("trip");
        // Already next month: more money can't show an earlier one.
        assertThat(result.scenarios().getFirst().step()).isEqualTo(on(TODAY.plusMonths(1), 0, 0));
        assertThat(result.baselineRank().projectedOn()).isEqualTo(TODAY.plusMonths(7));
        assertThat(result.scenarios().getFirst().rank()).isEqualTo(on(TODAY.plusMonths(5), 61, 2));
    }

    @Test
    void anExtraShiftCanTurnNoPaceIntoADate() {
        WorkMore result =
                workMore(List.of(BAR), TO_GOLD, Rank.SILVER, free("-600.00")).orElseThrow();

        TargetDate noPace = new TargetDate(ProjectionOutcome.NO_PACE, null, null, null);
        assertThat(result.baselineStep()).isEqualTo(noPace);
        assertThat(result.baselineRank()).isEqualTo(noPace);
        assertThat(result.scenarios().get(0).step()).isEqualTo(noPace);
        // 800 a month more leaves 200: 30 months. There is no earlier date to compare with.
        assertThat(result.scenarios().get(1).step())
                .isEqualTo(on(TODAY.plusMonths(30), null, null));
        assertThat(result.scenarios().get(2).rank())
                .isEqualTo(on(TODAY.plusMonths(10), null, null));
    }

    @Test
    void theFirstSourceWithAnEnteredShiftIsUsed() {
        IncomeSource salary = source().name("Office").build();
        IncomeSource rideshare =
                source().name("Rideshare")
                        .pays(IncomeType.GIG, PaySchedule.BIWEEKLY, "900.00")
                        .extraShift("320.00")
                        .build();
        IncomeSource paused = source().name("Old").extraShift("999.00").inactive().build();

        WorkMore result =
                workMore(
                                List.of(paused, salary, BAR, rideshare),
                                TO_GOLD,
                                Rank.SILVER,
                                free("1000.00"))
                        .orElseThrow();

        assertThat(result.sourceName()).isEqualTo("Rideshare");
        assertThat(result.sourceType()).isEqualTo(IncomeType.GIG);
        assertThat(result.estimated()).isFalse();
        assertThat(result.scenarios().getFirst().addedMonthly()).isEqualTo(d("1280.00"));
    }

    @Test
    void perDiemAndUnconfiguredGigHaveNoWorkMore() {
        WaterfallInputs in = free("1000.00");
        IncomeSource perDiem =
                source().name("Site")
                        .pays(IncomeType.PER_DIEM, PaySchedule.BIWEEKLY, "900.00")
                        .extraShift("320.00")
                        .build();
        IncomeSource gig =
                source().name("Rideshare")
                        .pays(IncomeType.GIG, PaySchedule.WEEKLY, "500.00")
                        .build();

        assertThat(workMore(List.of(perDiem), TO_GOLD, Rank.SILVER, in)).isEmpty();
        assertThat(workMore(List.of(gig), TO_GOLD, Rank.SILVER, in)).isEmpty();
    }

    @Test
    void nothingToShowWithoutShiftsHistoryOrAPlanLeft() {
        WaterfallInputs in = free("1000.00");
        assertThat(workMore(List.of(source().build()), TO_GOLD, Rank.SILVER, in)).isEmpty();
        assertThat(workMore(List.of(), TO_GOLD, Rank.SILVER, in)).isEmpty();
        assertThat(workMore(List.of(BAR), TO_GOLD, Rank.SILVER, unknownFree())).isEmpty();
        assertThat(workMore(List.of(BAR), layout(), Rank.LEGEND, in)).isEmpty();
    }

    // Never lead with "make more money": the step is about spending.
    @Test
    void nothingToShowWhileSpendingMoreThanComesIn() {
        PlanLayout layout =
                layout(
                        PlanRoutes.cashFlow(),
                        section(Rank.GOLD, fund(Rank.GOLD, "0.00", "6000.00")));

        assertThat(workMore(List.of(BAR), layout, Rank.SILVER, free("1000.00"))).isEmpty();
    }

    @Test
    void everyScenarioCountsTheEventAndSkipsOneWithNothingToSave() {
        PlanStep rent = pureCostChange("Rent", TODAY, "500.00", false);
        PlanStep gold = fund(Rank.GOLD, "0.00", "6000.00");
        WaterfallInputs in = PlanRoutes.with(free("1000.00"), change(1, "500.00"));

        WorkMore result =
                workMore(
                                List.of(BAR),
                                layout(gap(null, rent), section(Rank.GOLD, gold)),
                                Rank.SILVER,
                                in)
                        .orElseThrow();

        // Gold asks for 7,500: 15 months at 500, 9 at 900, 6 at 1,300, 5 at 1,700.
        assertThat(result.stepId()).isEqualTo(gold.id());
        assertThat(result.baselineStep().projectedOn()).isEqualTo(TODAY.plusMonths(15));
        assertThat(result.scenarios())
                .extracting(s -> s.step().projectedOn())
                .containsExactly(TODAY.plusMonths(9), TODAY.plusMonths(6), TODAY.plusMonths(5));
    }
}
