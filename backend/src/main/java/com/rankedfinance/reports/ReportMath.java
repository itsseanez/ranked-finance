package com.rankedfinance.reports;

import com.rankedfinance.categories.CategoryKind;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * Report numbers from month x category totals. Pure: no database, no clock. Money out is negative
 * in the input; spending comes out positive and a refund lowers it. Amounts are summed exactly and
 * rounded to cents (HALF_UP) only on the way out.
 */
public final class ReportMath {

    static final String INVESTED = "invested";
    static final String KEPT_IN_CASH = "kept_in_cash";
    static final String FROM_SAVINGS = "from_savings";
    static final String NET_REFUNDS = "net_refunds";
    static final String INCOME_REVERSED = "income_reversed";
    private static final String UNCATEGORIZED = "uncategorized";

    private ReportMath() {}

    static CashFlow cashFlow(
            List<MonthCategoryTotal> totals,
            Map<YearMonth, BigDecimal> invested,
            Map<String, String> groupOfCategory) {
        Map<String, BigDecimal> incomeByCategory = new TreeMap<>();
        Map<String, BigDecimal> spendingByGroup = new TreeMap<>();
        for (MonthCategoryTotal t : totals) {
            if (t.kind() == CategoryKind.INCOME) {
                incomeByCategory.merge(t.categoryKey(), t.amount(), BigDecimal::add);
            } else if (t.kind() == CategoryKind.SPENDING) {
                spendingByGroup.merge(
                        groupOf(t.categoryKey(), groupOfCategory),
                        t.amount().negate(),
                        BigDecimal::add);
            }
        }
        BigDecimal income = total(incomeByCategory);
        BigDecimal spending = total(spendingByGroup);
        BigDecimal investedTotal =
                invested.values().stream().reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal saved = income.subtract(spending);

        List<CashFlow.Flow> sources = positiveFlows(incomeByCategory);
        List<CashFlow.Flow> uses = positiveFlows(spendingByGroup);
        if (investedTotal.signum() > 0) {
            uses.add(new CashFlow.Flow(INVESTED, round(investedTotal)));
        }

        // Refunds beyond purchases (net-negative groups) fund the diagram as one source; income
        // categories that net negative are drawn as one use. Neither is income.
        BigDecimal netRefunds = negatedSum(spendingByGroup);
        BigDecimal incomeReversed = negatedSum(incomeByCategory);
        if (netRefunds.signum() > 0) {
            sources.add(new CashFlow.Flow(NET_REFUNDS, netRefunds));
        }
        BigDecimal gap = round(saved.subtract(investedTotal));
        BigDecimal kept = gap.max(BigDecimal.ZERO);
        BigDecimal fromSavings = gap.negate().max(BigDecimal.ZERO);
        if (fromSavings.signum() > 0) {
            sources.add(new CashFlow.Flow(FROM_SAVINGS, fromSavings));
        }
        if (kept.signum() > 0) {
            uses.add(new CashFlow.Flow(KEPT_IN_CASH, kept));
        }
        if (incomeReversed.signum() > 0) {
            uses.add(new CashFlow.Flow(INCOME_REVERSED, incomeReversed));
        }

        boolean noIncome = income.signum() <= 0;
        return new CashFlow(
                sources,
                uses,
                round(income),
                round(spending),
                round(investedTotal),
                round(saved),
                kept,
                fromSavings,
                noIncome ? null : rate(saved, income),
                noIncome);
    }

    static SpendingReport spending(
            List<MonthCategoryTotal> current,
            List<MonthCategoryTotal> previous,
            List<MonthCategoryTotal> averageWindow,
            int averageMonths,
            Map<String, String> groupOfCategory) {
        Map<String, BigDecimal> cur = byCategory(current);
        Map<String, BigDecimal> prev = byCategory(previous);
        Map<String, BigDecimal> win = byCategory(averageWindow);

        Set<String> keys = new LinkedHashSet<>(cur.keySet());
        keys.addAll(prev.keySet());
        Map<String, List<String>> categoriesOfGroup = new TreeMap<>();
        for (String key : keys) {
            categoriesOfGroup
                    .computeIfAbsent(groupOf(key, groupOfCategory), g -> new ArrayList<>())
                    .add(key);
        }

        List<SpendingReport.Line> groups = new ArrayList<>();
        for (Map.Entry<String, List<String>> e : categoriesOfGroup.entrySet()) {
            List<SpendingReport.Line> cats = new ArrayList<>();
            BigDecimal amount = BigDecimal.ZERO;
            BigDecimal before = BigDecimal.ZERO;
            BigDecimal window = BigDecimal.ZERO;
            for (String key : e.getValue()) {
                BigDecimal a = cur.getOrDefault(key, BigDecimal.ZERO);
                BigDecimal p = prev.getOrDefault(key, BigDecimal.ZERO);
                BigDecimal w = win.getOrDefault(key, BigDecimal.ZERO);
                amount = amount.add(a);
                before = before.add(p);
                window = window.add(w);
                cats.add(line(key, a, p, w, averageMonths, List.of()));
            }
            cats.sort(lineOrder());
            groups.add(line(e.getKey(), amount, before, window, averageMonths, cats));
        }
        groups.sort(lineOrder());

        Map<YearMonth, Map<String, BigDecimal>> byMonth = new TreeMap<>();
        for (MonthCategoryTotal t : current) {
            if (t.kind() != CategoryKind.SPENDING) {
                continue;
            }
            byMonth.computeIfAbsent(t.month(), m -> new TreeMap<>())
                    .merge(
                            groupOf(t.categoryKey(), groupOfCategory),
                            t.amount().negate(),
                            BigDecimal::add);
        }
        List<SpendingReport.MonthRow> months = new ArrayList<>();
        byMonth.forEach(
                (m, byGroup) -> {
                    Map<String, BigDecimal> rounded = new TreeMap<>();
                    byGroup.forEach((g, v) -> rounded.put(g, round(v)));
                    months.add(new SpendingReport.MonthRow(m, rounded, round(total(byGroup))));
                });

        return new SpendingReport(
                groups,
                months,
                round(total(cur)),
                round(total(prev)),
                average(total(win), averageMonths));
    }

    static IncomeSpending incomeSpending(
            List<MonthCategoryTotal> totals,
            List<YearMonth> months,
            IncomeSpendingBuckets.Unit unit,
            List<IncomeSpendingBuckets.Bucket> buckets) {
        Map<YearMonth, BigDecimal> income = new TreeMap<>();
        Map<YearMonth, BigDecimal> spending = new TreeMap<>();
        for (MonthCategoryTotal t : totals) {
            if (t.kind() == CategoryKind.INCOME) {
                income.merge(t.month(), t.amount(), BigDecimal::add);
            } else if (t.kind() == CategoryKind.SPENDING) {
                spending.merge(t.month(), t.amount().negate(), BigDecimal::add);
            }
        }
        List<IncomeSpending.Month> rows = new ArrayList<>();
        BigDecimal allIncome = BigDecimal.ZERO;
        for (YearMonth m : months) {
            BigDecimal in = income.getOrDefault(m, BigDecimal.ZERO);
            BigDecimal out = spending.getOrDefault(m, BigDecimal.ZERO);
            BigDecimal saved = in.subtract(out);
            allIncome = allIncome.add(in);
            rows.add(
                    new IncomeSpending.Month(
                            m,
                            round(in),
                            round(out),
                            round(saved),
                            in.signum() <= 0 ? null : rate(saved, in)));
        }
        return new IncomeSpending(rows, allIncome.signum() <= 0, unit, buckets);
    }

    private static SpendingReport.Line line(
            String key,
            BigDecimal amount,
            BigDecimal previous,
            BigDecimal window,
            int averageMonths,
            List<SpendingReport.Line> categories) {
        return new SpendingReport.Line(
                key, round(amount), round(previous), average(window, averageMonths), categories);
    }

    private static Comparator<SpendingReport.Line> lineOrder() {
        return Comparator.comparing(SpendingReport.Line::amount)
                .reversed()
                .thenComparing(SpendingReport.Line::key);
    }

    static Map<String, BigDecimal> byCategory(List<MonthCategoryTotal> totals) {
        Map<String, BigDecimal> out = new TreeMap<>();
        for (MonthCategoryTotal t : totals) {
            if (t.kind() == CategoryKind.SPENDING) {
                out.merge(t.categoryKey(), t.amount().negate(), BigDecimal::add);
            }
        }
        return out;
    }

    /** Net amounts above zero, largest first, then by key. Amounts are rounded. */
    private static List<CashFlow.Flow> positiveFlows(Map<String, BigDecimal> net) {
        List<CashFlow.Flow> flows = new ArrayList<>();
        net.forEach(
                (k, v) -> {
                    BigDecimal cents = round(v);
                    if (cents.signum() > 0) {
                        flows.add(new CashFlow.Flow(k, cents));
                    }
                });
        flows.sort(
                Comparator.comparing(CashFlow.Flow::amount)
                        .reversed()
                        .thenComparing(CashFlow.Flow::key));
        return flows;
    }

    /** The total of everything that nets below zero, as a positive number. */
    private static BigDecimal negatedSum(Map<String, BigDecimal> net) {
        BigDecimal sum = BigDecimal.ZERO;
        for (BigDecimal v : net.values()) {
            BigDecimal cents = round(v);
            if (cents.signum() < 0) {
                sum = sum.subtract(cents);
            }
        }
        return sum;
    }

    static String groupOf(String categoryKey, Map<String, String> groupOfCategory) {
        String group = groupOfCategory.get(categoryKey);
        if (group != null) {
            return group;
        }
        if (UNCATEGORIZED.equals(categoryKey)) {
            return UNCATEGORIZED;
        }
        int dot = categoryKey.indexOf('.');
        return dot < 0 ? categoryKey : categoryKey.substring(0, dot);
    }

    private static BigDecimal total(Map<String, BigDecimal> values) {
        return values.values().stream().reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    static BigDecimal average(BigDecimal windowTotal, int months) {
        if (months < 2) {
            return null;
        }
        return windowTotal.divide(BigDecimal.valueOf(months), 2, RoundingMode.HALF_UP);
    }

    /**
     * {@code saved} as a whole percent of {@code income}, which must be above zero. Capped at what
     * an int holds: a few cents of income beside a house's down payment is a percent far beyond it.
     */
    static Integer rate(BigDecimal saved, BigDecimal income) {
        return saved.multiply(BigDecimal.valueOf(100))
                .divide(income, 0, RoundingMode.HALF_UP)
                .max(BigDecimal.valueOf(Integer.MIN_VALUE))
                .min(BigDecimal.valueOf(Integer.MAX_VALUE))
                .intValueExact();
    }

    static BigDecimal round(BigDecimal v) {
        return v.setScale(2, RoundingMode.HALF_UP);
    }
}
