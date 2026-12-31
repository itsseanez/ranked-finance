package com.rankedfinance.plan;

import com.rankedfinance.plan.PlanWaterfall.WaterfallInputs;
import com.rankedfinance.ranks.Outcome;
import com.rankedfinance.ranks.Rank;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * Pay above the steady amount, and what putting all of it toward the plan today would save. Pure.
 * It never changes the plan's dates.
 *
 * @param period the month it was earned in
 * @param steadyMonthly the steady pay the plan counts on
 * @param earnedIncome what that month's earned deposits came to
 * @param extraAmount how much of it was above steady pay
 * @param stepId Step 1 of the route; null when the route is finished
 * @param stepDaysCloser the days it brings Step 1 closer, 0 or more; null when Step 1 has no date
 *     to bring closer (it takes no money, or nothing is free for the plan)
 * @param rank the next rank; null when every rank is met
 * @param rankDaysCloser the same for the next rank
 */
public record ExtraPay(
        Period period,
        BigDecimal steadyMonthly,
        BigDecimal earnedIncome,
        BigDecimal extraAmount,
        String stepId,
        Integer stepDaysCloser,
        Rank rank,
        Integer rankDaysCloser) {

    public enum Period {
        CURRENT_MONTH,
        LAST_MONTH;

        /** The lower-case wire value, such as {@code last_month}. */
        public String key() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    /**
     * This month's extra so far, or else last month's. Empty when neither passed the steady pay, or
     * there is no steady pay to pass.
     */
    public static Optional<ExtraPay> of(
            BigDecimal steadyMonthly,
            BigDecimal mtdEarnedIncome,
            BigDecimal lastCompleteMonthEarnedIncome,
            PlanLayout layout,
            Map<Rank, Outcome> todayOutcomes,
            WaterfallInputs baseInputs,
            LocalDate today) {
        if (steadyMonthly.signum() <= 0) {
            return Optional.empty();
        }
        Period period;
        BigDecimal earned;
        if (mtdEarnedIncome.compareTo(steadyMonthly) > 0) {
            period = Period.CURRENT_MONTH;
            earned = mtdEarnedIncome;
        } else if (lastCompleteMonthEarnedIncome.compareTo(steadyMonthly) > 0) {
            period = Period.LAST_MONTH;
            earned = lastCompleteMonthEarnedIncome;
        } else {
            return Optional.empty();
        }
        BigDecimal extra = earned.subtract(steadyMonthly);

        PlanTargets targets = PlanTargets.of(layout, todayOutcomes);
        Map<String, BigDecimal> before =
                PlanWaterfall.finishTimes(layout, baseInputs, BigDecimal.ZERO);
        Map<String, BigDecimal> after = PlanWaterfall.finishTimes(layout, baseInputs, extra);
        return Optional.of(
                new ExtraPay(
                        period,
                        steadyMonthly,
                        earned,
                        extra,
                        targets.stepId(),
                        targets.step() == null
                                ? null
                                : daysCloser(
                                        before.get(targets.stepId()),
                                        after.get(targets.stepId()),
                                        today),
                        targets.rank(),
                        targets.rank() == null
                                ? null
                                : daysCloser(
                                        rankTime(targets.rank(), layout, todayOutcomes, before),
                                        rankTime(targets.rank(), layout, todayOutcomes, after),
                                        today)));
    }

    /**
     * When the rank would be held: the last finish among its steps and those of every unmet rank
     * below it, as {@link PlanWaterfall#run} dates it. Null when one of them has no date.
     */
    private static BigDecimal rankTime(
            Rank target,
            PlanLayout layout,
            Map<Rank, Outcome> todayOutcomes,
            Map<String, BigDecimal> times) {
        List<PlanStep> steps =
                layout.route().stream().flatMap(s -> PlanTargets.steps(s).stream()).toList();
        BigDecimal latest = null;
        for (Rank rank : Rank.values()) {
            if (rank.compareTo(target) > 0) {
                break;
            }
            if (!PlanTargets.unmet(rank, todayOutcomes)) {
                continue;
            }
            List<PlanStep> open =
                    steps.stream().filter(s -> s.rank() == rank && !s.done()).toList();
            if (open.isEmpty()) {
                return null; // unmet with no step that would change it
            }
            for (PlanStep step : open) {
                BigDecimal time = times.get(step.id());
                if (time == null) {
                    return null;
                }
                latest = latest == null ? time : latest.max(time);
            }
        }
        return latest;
    }

    private static Integer daysCloser(BigDecimal before, BigDecimal after, LocalDate today) {
        if (before == null || after == null) {
            return null;
        }
        return daysFrom(today, before)
                .subtract(daysFrom(today, after))
                .max(BigDecimal.ZERO)
                .setScale(0, RoundingMode.HALF_UP)
                .intValueExact();
    }

    /** {@code months} from today in days, a part of a month counting that part of its days. */
    private static BigDecimal daysFrom(LocalDate today, BigDecimal months) {
        int whole = months.intValue();
        LocalDate start = today.plusMonths(whole);
        long length = ChronoUnit.DAYS.between(start, today.plusMonths(whole + 1L));
        return months.subtract(BigDecimal.valueOf(whole))
                .multiply(BigDecimal.valueOf(length))
                .add(BigDecimal.valueOf(ChronoUnit.DAYS.between(today, start)));
    }
}
