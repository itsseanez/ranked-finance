package com.rankedfinance.plan;

import com.rankedfinance.plan.PlanWaterfall.WaterfallInputs;
import com.rankedfinance.plan.SteadyPay.ShiftPay;
import com.rankedfinance.plan.WaterfallResult.StepDate;
import com.rankedfinance.plan.WorkMore.Scenario;
import com.rankedfinance.plan.WorkMore.TargetDate;
import com.rankedfinance.ranks.Outcome;
import com.rankedfinance.ranks.Projection;
import com.rankedfinance.ranks.ProjectionOutcome;
import com.rankedfinance.ranks.Rank;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * "Work more, rank up sooner": reruns the plan with one, two, and three extra shifts a week. Pure.
 */
public final class WorkMoreCalculator {

    private static final int MOST_EXTRA_SHIFTS = 3;

    /** As steady pay counts weeks: every month has four. */
    private static final int WEEKS_PER_MONTH = PaySchedule.WEEKLY.steadyPeriodsPerMonth();

    private WorkMoreCalculator() {}

    /**
     * Empty when no active source has shifts to pick up, when what is free for the plan is unknown,
     * when the plan first asks to spend less than comes in (no step has a date then, and the way
     * out is never to earn more), and when there is nothing left to reach. {@code sources} are in
     * the household's order: the first with an entered shift amount is used, else the first whose
     * type takes extra work.
     */
    public static Optional<WorkMore> calculate(
            List<IncomeSource> sources,
            PlanLayout layout,
            Map<Rank, Outcome> todayOutcomes,
            WaterfallInputs baseInputs,
            LocalDate today) {
        Optional<IncomeSource> chosen = primaryShiftSource(sources);
        PlanTargets targets = PlanTargets.of(layout, todayOutcomes);
        if (chosen.isEmpty()
                || layout.cashFlowBlocked()
                || baseInputs.free().isEmpty()
                || (targets.step() == null && targets.rank() == null)) {
            return Optional.empty();
        }
        IncomeSource source = chosen.get();
        ShiftPay shift = SteadyPay.effectiveShiftPay(source).orElseThrow();
        FreeMoney free = baseInputs.free().get();

        WaterfallResult base = PlanWaterfall.run(layout, todayOutcomes, baseInputs, today);
        TargetDate baseStep = stepDate(targets, base, null, today);
        TargetDate baseRank = rankDate(targets, base, null);
        List<Scenario> scenarios = new ArrayList<>();
        for (int shifts = 1; shifts <= MOST_EXTRA_SHIFTS; shifts++) {
            BigDecimal added = addedMonthly(shift, shifts);
            WaterfallResult more =
                    PlanWaterfall.run(
                            layout,
                            todayOutcomes,
                            baseInputs.withFree(free.earningMore(added)),
                            today);
            scenarios.add(
                    new Scenario(
                            shifts,
                            added,
                            stepDate(targets, more, baseStep, today),
                            rankDate(targets, more, baseRank)));
        }
        return Optional.of(
                new WorkMore(
                        source.id(),
                        source.name(),
                        source.type(),
                        shift.amount(),
                        shift.estimated(),
                        targets.stepId(),
                        targets.rank(),
                        baseStep,
                        baseRank,
                        List.copyOf(scenarios)));
    }

    /** What {@code shifts} more shifts every week add to a month. */
    static BigDecimal addedMonthly(ShiftPay shift, int shifts) {
        return shift.amount().multiply(BigDecimal.valueOf((long) shifts * WEEKS_PER_MONTH));
    }

    /**
     * The active source whose shifts are counted: the first with an entered shift amount, else the
     * first whose type takes extra work. Empty for a household with only salaries.
     */
    static Optional<IncomeSource> primaryShiftSource(List<IncomeSource> sources) {
        List<IncomeSource> active = sources.stream().filter(IncomeSource::active).toList();
        return active.stream()
                .filter(s -> s.type().allowsExtraWork() && s.extraShiftAmount() != null)
                .findFirst()
                .or(() -> active.stream().filter(s -> s.type().supportsExtraWork()).findFirst());
    }

    private static TargetDate stepDate(
            PlanTargets targets, WaterfallResult result, TargetDate baseline, LocalDate today) {
        if (targets.step() == null) {
            return null;
        }
        StepDate date = result.steps().get(targets.stepId());
        return compared(
                date.outcome(),
                date.outcome() == ProjectionOutcome.PROJECTED
                        ? today.plusMonths(date.months())
                        : null,
                baseline);
    }

    private static TargetDate rankDate(
            PlanTargets targets, WaterfallResult result, TargetDate baseline) {
        if (targets.rank() == null) {
            return null;
        }
        Projection projection = result.ranks().get(targets.rank());
        return compared(projection.outcome(), projection.projectedOn(), baseline);
    }

    private static TargetDate compared(
            ProjectionOutcome outcome, LocalDate date, TargetDate baseline) {
        if (date == null || baseline == null || baseline.projectedOn() == null) {
            return new TargetDate(outcome, date, null, null);
        }
        LocalDate before = baseline.projectedOn();
        long days = ChronoUnit.DAYS.between(date, before);
        long months = ChronoUnit.MONTHS.between(YearMonth.from(date), YearMonth.from(before));
        return new TargetDate(outcome, date, (int) Math.max(0, days), (int) Math.max(0, months));
    }
}
