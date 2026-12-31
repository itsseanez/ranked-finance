package com.rankedfinance.reports;

import com.rankedfinance.accounts.AccountGroups;
import com.rankedfinance.categories.CategoryKind;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;

/**
 * The numbers only the recaps have: comparisons, rankings, and which periods have a recap. Pure: no
 * database, no clock. Every total starts from {@link ReportMath}, so a recap and the report for the
 * same period and view always agree. A {@code previous} list of null means there was no earlier
 * period to compare with (an empty one means that period had no money in or out).
 */
final class RecapMath {

    /** How many categories a monthly recap lists, in each of its two lists. */
    static final int TOP_CATEGORIES = 5;

    /** An average needs at least this many months, as on the Reports page. */
    static final int MIN_AVERAGE_MONTHS = 2;

    private RecapMath() {}

    /** Changes are now minus before; {@code savingsRateChange} is in percentage points. */
    record PeriodDelta(
            BigDecimal previousIncome,
            BigDecimal previousSpending,
            BigDecimal previousSaved,
            Integer previousSavingsRate,
            BigDecimal incomeChange,
            BigDecimal spendingChange,
            BigDecimal savedChange,
            Integer savingsRateChange) {}

    /** The monthly average over {@code months} complete months, and now minus that average. */
    record AverageComparison(
            int months,
            BigDecimal income,
            BigDecimal spending,
            BigDecimal saved,
            Integer savingsRate,
            BigDecimal incomeChange,
            BigDecimal spendingChange,
            BigDecimal savedChange,
            Integer savingsRateChange) {}

    /** {@code previous} and {@code average} are null when there is nothing to compare with. */
    record RecapSummary(
            BigDecimal income,
            BigDecimal spending,
            BigDecimal saved,
            BigDecimal invested,
            Integer savingsRate,
            PeriodDelta previous,
            AverageComparison average) {}

    static RecapSummary summary(
            CashFlow current,
            List<MonthCategoryTotal> previous,
            List<MonthCategoryTotal> averageWindow,
            int averageMonths) {
        PeriodDelta delta = null;
        if (previous != null) {
            BigDecimal income = ReportMath.round(income(previous));
            BigDecimal spending = ReportMath.round(spending(previous));
            BigDecimal saved = income.subtract(spending);
            Integer rate = rate(saved, income);
            delta =
                    new PeriodDelta(
                            income,
                            spending,
                            saved,
                            rate,
                            current.income().subtract(income),
                            current.spending().subtract(spending),
                            current.saved().subtract(saved),
                            minus(current.savingsRate(), rate));
        }
        AverageComparison average = null;
        if (averageMonths >= MIN_AVERAGE_MONTHS) {
            BigDecimal windowIncome = income(averageWindow);
            BigDecimal windowSpending = spending(averageWindow);
            BigDecimal income = ReportMath.average(windowIncome, averageMonths);
            BigDecimal spending = ReportMath.average(windowSpending, averageMonths);
            // From the two rounded averages, so the three on the page add up to the cent.
            BigDecimal saved = income.subtract(spending);
            Integer rate = rate(windowIncome.subtract(windowSpending), windowIncome);
            average =
                    new AverageComparison(
                            averageMonths,
                            income,
                            spending,
                            saved,
                            rate,
                            current.income().subtract(income),
                            current.spending().subtract(spending),
                            current.saved().subtract(saved),
                            minus(current.savingsRate(), rate));
        }
        return new RecapSummary(
                current.income(),
                current.spending(),
                current.saved(),
                current.invested(),
                current.savingsRate(),
                delta,
                average);
    }

    /** One panel group; for credit cards and loans a positive {@code change} is debt paid down. */
    record GroupChange(String group, BigDecimal start, BigDecimal end, BigDecimal change) {}

    /** The first and last day in the period with balances, which may be later than its start. */
    record NetWorthRecap(
            LocalDate startDate,
            LocalDate endDate,
            BigDecimal startTotal,
            BigDecimal endTotal,
            BigDecimal changeTotal,
            List<GroupChange> groups) {}

    /** Null when no account had a balance in the period. */
    static NetWorthRecap netWorth(NetWorthByType.NetWorthView view) {
        if (view.points().isEmpty()) {
            return null;
        }
        NetWorthByType.Point first = view.points().getFirst();
        NetWorthByType.Point last = view.points().getLast();
        List<GroupChange> groups =
                AccountGroups.KEYS.stream()
                        .filter(view.change()::containsKey)
                        .map(
                                key ->
                                        new GroupChange(
                                                key,
                                                first.byGroup().get(key),
                                                last.byGroup().get(key),
                                                view.change().get(key)))
                        .toList();
        return new NetWorthRecap(
                first.date(),
                last.date(),
                first.total(),
                last.total(),
                last.total().subtract(first.total()),
                groups);
    }

    /**
     * {@code previous} is null with no earlier period, {@code monthlyAverage} and {@code
     * changeFromAverage} with fewer than two months to average.
     */
    record CategoryLine(
            String key,
            String groupKey,
            BigDecimal amount,
            BigDecimal previous,
            BigDecimal monthlyAverage,
            BigDecimal changeFromAverage) {}

    /** The categories (not groups) with the most spending, biggest first, then by key. */
    static List<CategoryLine> topCategories(
            List<MonthCategoryTotal> current,
            List<MonthCategoryTotal> previous,
            List<MonthCategoryTotal> averageWindow,
            int averageMonths,
            Map<String, String> groupOfCategory) {
        Map<String, BigDecimal> now = ReportMath.byCategory(current);
        Map<String, BigDecimal> before = previous == null ? null : ReportMath.byCategory(previous);
        Map<String, BigDecimal> window = ReportMath.byCategory(averageWindow);
        List<CategoryLine> lines = new ArrayList<>();
        now.forEach(
                (key, exact) -> {
                    BigDecimal amount = ReportMath.round(exact);
                    if (amount.signum() <= 0) {
                        return;
                    }
                    BigDecimal average =
                            ReportMath.average(
                                    window.getOrDefault(key, BigDecimal.ZERO), averageMonths);
                    lines.add(
                            new CategoryLine(
                                    key,
                                    ReportMath.groupOf(key, groupOfCategory),
                                    amount,
                                    before == null
                                            ? null
                                            : ReportMath.round(
                                                    before.getOrDefault(key, BigDecimal.ZERO)),
                                    average,
                                    average == null ? null : amount.subtract(average)));
                });
        lines.sort(
                Comparator.comparing(CategoryLine::amount)
                        .reversed()
                        .thenComparing(CategoryLine::key));
        return List.copyOf(lines.subList(0, Math.min(TOP_CATEGORIES, lines.size())));
    }

    /** {@code percentChange} is a whole percent of the average, null when that isn't above 0. */
    record CategoryChange(
            String key,
            String groupKey,
            BigDecimal amount,
            BigDecimal monthlyAverage,
            BigDecimal change,
            Integer percentChange) {}

    /**
     * The categories furthest from their monthly average, either way. A category with an average
     * and nothing this month counts too: stopping is a change. Empty with fewer than two months to
     * average.
     */
    static List<CategoryChange> biggestChanges(
            List<MonthCategoryTotal> current,
            List<MonthCategoryTotal> averageWindow,
            int averageMonths,
            Map<String, String> groupOfCategory) {
        if (averageMonths < MIN_AVERAGE_MONTHS) {
            return List.of();
        }
        Map<String, BigDecimal> now = ReportMath.byCategory(current);
        Map<String, BigDecimal> window = ReportMath.byCategory(averageWindow);
        Set<String> keys = new TreeSet<>(now.keySet());
        keys.addAll(window.keySet());
        return keys.stream()
                .map(
                        key -> {
                            BigDecimal amount =
                                    ReportMath.round(now.getOrDefault(key, BigDecimal.ZERO));
                            BigDecimal average =
                                    ReportMath.average(
                                            window.getOrDefault(key, BigDecimal.ZERO),
                                            averageMonths);
                            BigDecimal change = amount.subtract(average);
                            return new CategoryChange(
                                    key,
                                    ReportMath.groupOf(key, groupOfCategory),
                                    amount,
                                    average,
                                    change,
                                    percentOf(change, average));
                        })
                .filter(c -> c.change().signum() != 0)
                .sorted(
                        Comparator.comparing((CategoryChange c) -> c.change().abs())
                                .reversed()
                                .thenComparing(CategoryChange::change, Comparator.reverseOrder())
                                .thenComparing(CategoryChange::key))
                .limit(TOP_CATEGORIES)
                .toList();
    }

    /**
     * {@code previous} and {@code change} are null with no earlier period; {@code percentChange}
     * also when the group had no spending in it. {@code share} is a whole percent of the spending
     * of every group above zero, as the Reports donut shows it: null for a group at or below zero,
     * and when refunds beat spending overall.
     */
    record GroupLine(
            String key,
            BigDecimal amount,
            BigDecimal previous,
            BigDecimal change,
            Integer percentChange,
            Integer share) {}

    /** Every spending group of the period, plus any that only the earlier one had. */
    static List<GroupLine> groups(
            List<MonthCategoryTotal> current,
            List<MonthCategoryTotal> previous,
            Map<String, String> groupOfCategory) {
        SpendingReport report =
                ReportMath.spending(
                        current,
                        previous == null ? List.of() : previous,
                        List.of(),
                        0,
                        groupOfCategory);
        BigDecimal positive =
                report.groups().stream()
                        .map(SpendingReport.Line::amount)
                        .filter(amount -> amount.signum() > 0)
                        .reduce(BigDecimal.ZERO, BigDecimal::add);
        boolean hasShares = report.total().signum() > 0;
        return report.groups().stream()
                .filter(g -> g.amount().signum() != 0 || g.previous().signum() > 0)
                .map(
                        g -> {
                            BigDecimal before = previous == null ? null : g.previous();
                            BigDecimal change = before == null ? null : g.amount().subtract(before);
                            return new GroupLine(
                                    g.key(),
                                    g.amount(),
                                    before,
                                    change,
                                    before == null ? null : percentOf(change, before),
                                    hasShares && g.amount().signum() > 0
                                            ? percentOf(g.amount(), positive)
                                            : null);
                        })
                .toList();
    }

    /** Either is null when there aren't enough months to name it. */
    record BestAndWorst(IncomeSpending.Month best, IncomeSpending.Month worst) {}

    /**
     * The months with the highest and lowest savings rate (then most and least saved), among months
     * that ended before today and had income. One such month is the best one only.
     */
    static BestAndWorst bestAndWorst(List<IncomeSpending.Month> months, LocalDate today) {
        List<IncomeSpending.Month> ranked =
                months.stream()
                        .filter(m -> isComplete(m.month(), today) && m.savingsRate() != null)
                        // The month breaks ties, so two equal months never name one month twice.
                        .sorted(
                                Comparator.comparing(IncomeSpending.Month::savingsRate)
                                        .thenComparing(IncomeSpending.Month::saved)
                                        .thenComparing(IncomeSpending.Month::month))
                        .toList();
        return new BestAndWorst(
                ranked.isEmpty() ? null : ranked.getLast(),
                ranked.size() < 2 ? null : ranked.getFirst());
    }

    /** {@code yearToDate} is true for the current year, which runs to today. */
    record RecapYear(int year, boolean yearToDate) {}

    /** The months and years with a recap, newest first. */
    record Periods(List<YearMonth> months, List<RecapYear> years) {}

    static Periods periods(Optional<LocalDate> earliest, LocalDate today) {
        List<YearMonth> months = new ArrayList<>();
        List<RecapYear> years = new ArrayList<>();
        if (earliest.isPresent() && !earliest.get().isAfter(today)) {
            YearMonth first = YearMonth.from(earliest.get());
            for (YearMonth m = YearMonth.from(today).minusMonths(1);
                    !m.isBefore(first);
                    m = m.minusMonths(1)) {
                months.add(m);
            }
            for (int year = today.getYear(); year >= first.getYear(); year--) {
                if (hasYearRecap(year, today)) {
                    years.add(new RecapYear(year, year == today.getYear()));
                }
            }
        }
        return new Periods(months, years);
    }

    /** A month's recap opens once the month is over. */
    static boolean isComplete(YearMonth month, LocalDate today) {
        return month.atEndOfMonth().isBefore(today);
    }

    /** Past years, and from February the current one, once it has a complete month. */
    static boolean hasYearRecap(int year, LocalDate today) {
        return year < today.getYear() || (year == today.getYear() && today.getMonthValue() >= 2);
    }

    private static BigDecimal income(List<MonthCategoryTotal> totals) {
        return totals.stream()
                .filter(t -> t.kind() == CategoryKind.INCOME)
                .map(MonthCategoryTotal::amount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private static BigDecimal spending(List<MonthCategoryTotal> totals) {
        return totals.stream()
                .filter(t -> t.kind() == CategoryKind.SPENDING)
                .map(MonthCategoryTotal::amount)
                .reduce(BigDecimal.ZERO, BigDecimal::add)
                .negate();
    }

    private static Integer rate(BigDecimal saved, BigDecimal income) {
        return percentOf(saved, income);
    }

    /** A whole percent (HALF_UP), or null when {@code whole} isn't above zero. */
    private static Integer percentOf(BigDecimal part, BigDecimal whole) {
        return whole.signum() <= 0 ? null : ReportMath.rate(part, whole);
    }

    private static Integer minus(Integer now, Integer before) {
        return now == null || before == null
                ? null
                : Math.clamp((long) now - before, Integer.MIN_VALUE, Integer.MAX_VALUE);
    }
}
