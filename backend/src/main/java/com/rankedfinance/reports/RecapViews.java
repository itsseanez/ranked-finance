package com.rankedfinance.reports;

import static com.rankedfinance.reports.ReportResponse.money;

import com.rankedfinance.reports.RecapMath.AverageComparison;
import com.rankedfinance.reports.RecapMath.NetWorthRecap;
import com.rankedfinance.reports.RecapMath.PeriodDelta;
import com.rankedfinance.reports.RecapMath.RecapSummary;
import com.rankedfinance.reports.ReportTotals.TagSpendingTotal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * The parts the monthly and yearly recaps share. Money is a decimal string (ADR 0017), percents are
 * whole numbers, and every change is this period minus the one it is compared with.
 */
public final class RecapViews {

    private RecapViews() {}

    /**
     * Income, spending, saved, and invested. {@code savingsRate} is null with no income; {@code
     * previous} with no earlier period; {@code average} (monthly recaps only) with fewer than two
     * complete months to average.
     */
    public record RecapSummaryView(
            String income,
            String spending,
            String saved,
            String invested,
            Integer savingsRate,
            RecapPreviousView previous,
            RecapAverageView average) {

        static RecapSummaryView of(RecapSummary s) {
            return new RecapSummaryView(
                    money(s.income()),
                    money(s.spending()),
                    money(s.saved()),
                    money(s.invested()),
                    s.savingsRate(),
                    RecapPreviousView.of(s.previous()),
                    RecapAverageView.of(s.average()));
        }
    }

    /** {@code savingsRateChange} is in percentage points, null when either rate is. */
    public record RecapPreviousView(
            String income,
            String spending,
            String saved,
            Integer savingsRate,
            String incomeChange,
            String spendingChange,
            String savedChange,
            Integer savingsRateChange) {

        static RecapPreviousView of(PeriodDelta d) {
            return d == null
                    ? null
                    : new RecapPreviousView(
                            money(d.previousIncome()),
                            money(d.previousSpending()),
                            money(d.previousSaved()),
                            d.previousSavingsRate(),
                            money(d.incomeChange()),
                            money(d.spendingChange()),
                            money(d.savedChange()),
                            d.savingsRateChange());
        }
    }

    /** The average of {@code months} complete months, the recap's own month included. */
    public record RecapAverageView(
            int months,
            String income,
            String spending,
            String saved,
            Integer savingsRate,
            String incomeChange,
            String spendingChange,
            String savedChange,
            Integer savingsRateChange) {

        static RecapAverageView of(AverageComparison a) {
            return a == null
                    ? null
                    : new RecapAverageView(
                            a.months(),
                            money(a.income()),
                            money(a.spending()),
                            money(a.saved()),
                            a.savingsRate(),
                            money(a.incomeChange()),
                            money(a.spendingChange()),
                            money(a.savedChange()),
                            a.savingsRateChange());
        }
    }

    /** For credit cards and loans, positive means debt fell. */
    public record RecapNetWorthGroup(String group, String start, String end, String change) {}

    /**
     * Net worth on the first and last day of the period with balances. {@code groups} has only the
     * account groups with any, in the Accounts page's order.
     */
    public record RecapNetWorthView(
            LocalDate startDate,
            LocalDate endDate,
            String startTotal,
            String endTotal,
            String changeTotal,
            List<RecapNetWorthGroup> groups) {

        static RecapNetWorthView of(NetWorthRecap n) {
            return n == null
                    ? null
                    : new RecapNetWorthView(
                            n.startDate(),
                            n.endDate(),
                            money(n.startTotal()),
                            money(n.endTotal()),
                            money(n.changeTotal()),
                            n.groups().stream()
                                    .map(
                                            g ->
                                                    new RecapNetWorthGroup(
                                                            g.group(),
                                                            money(g.start()),
                                                            money(g.end()),
                                                            money(g.change())))
                                    .toList());
        }
    }

    /** {@code count} is the spending transactions with the tag, refunds included. */
    public record RecapTag(UUID id, String name, String color, String spending, int count) {

        static List<RecapTag> of(List<TagSpendingTotal> tags) {
            return tags.stream()
                    .map(
                            t ->
                                    new RecapTag(
                                            t.id(),
                                            t.name(),
                                            t.color(),
                                            money(t.spending()),
                                            t.transactionCount()))
                    .toList();
        }
    }
}
