package com.rankedfinance.reports;

import static org.assertj.core.api.Assertions.assertThat;

import com.rankedfinance.categories.CategoryKind;
import com.rankedfinance.reports.IncomeSpendingBuckets.Bucket;
import com.rankedfinance.reports.IncomeSpendingBuckets.Unit;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import org.junit.jupiter.api.Test;

class IncomeSpendingBucketsTest {

    static final LocalDate TODAY = LocalDate.of(2026, 12, 25);

    private static ReportRange range(String key) {
        return ReportRange.parse(key, TODAY);
    }

    private static Unit unit(String key) {
        return IncomeSpendingBuckets.unitOf(range(key));
    }

    private static LocalDate day(int month, int day) {
        return LocalDate.of(2026, month, day);
    }

    private static DayFlow flow(LocalDate date, String income, String spending) {
        return new DayFlow(date, new BigDecimal(income), new BigDecimal(spending));
    }

    private static Bucket startingOn(List<Bucket> buckets, LocalDate start) {
        return buckets.stream().filter(b -> b.start().equals(start)).findFirst().orElseThrow();
    }

    private static void assertEmpty(Bucket b) {
        assertThat(b.income()).isNull();
        assertThat(b.spending()).isNull();
        assertThat(b.saved()).isNull();
        assertThat(b.savedSoFar()).isNull();
        assertThat(b.savingsRate()).isNull();
    }

    @Test
    void eachPeriodPicksItsUnit() {
        assertThat(unit("this_month")).isEqualTo(Unit.DAY);
        assertThat(unit("last_month")).isEqualTo(Unit.DAY);
        assertThat(unit("month:2026-11")).isEqualTo(Unit.DAY);
        assertThat(unit("this_quarter")).isEqualTo(Unit.WEEK);
        assertThat(unit("quarter:2026-Q3")).isEqualTo(Unit.WEEK);
        assertThat(unit("ytd")).isEqualTo(Unit.MONTH);
        assertThat(unit("year:2025")).isEqualTo(Unit.MONTH);
        assertThat(unit("last_12_months")).isEqualTo(Unit.MONTH);
    }

    @Test
    void customRangesPickTheUnitByLength() {
        assertThat(unit("custom:2026-01-01..2026-01-31")).isEqualTo(Unit.DAY); // 31 days
        assertThat(unit("custom:2026-01-01..2026-02-01")).isEqualTo(Unit.WEEK); // 32
        assertThat(unit("custom:2026-01-01..2026-04-02")).isEqualTo(Unit.WEEK); // 92
        assertThat(unit("custom:2026-01-01..2026-04-03")).isEqualTo(Unit.MONTH); // 93
        assertThat(unit("custom:2023-01-01..2025-12-31")).isEqualTo(Unit.MONTH); // 36 months
        assertThat(unit("custom:2023-01-01..2026-01-01")).isEqualTo(Unit.YEAR); // 37
    }

    @Test
    void weeksStartOnMondayAndAreCutAtTheEdges() {
        List<Bucket> weeks = IncomeSpendingBuckets.fromDays(range("this_quarter"), List.of());

        assertThat(weeks).hasSize(14);
        assertThat(weeks.get(0).start()).isEqualTo(day(10, 1));
        assertThat(weeks.get(0).end()).isEqualTo(day(10, 4));
        assertThat(weeks.get(1).start()).isEqualTo(day(10, 5));
        assertThat(weeks.get(1).end()).isEqualTo(day(10, 11));
        assertThat(weeks.getLast().start()).isEqualTo(day(12, 28));
        assertThat(weeks.getLast().end()).isEqualTo(day(12, 31));
    }

    @Test
    void daysAfterTodayAreEmpty() {
        List<Bucket> days = IncomeSpendingBuckets.fromDays(range("this_month"), List.of());

        assertThat(days).hasSize(31);
        Bucket today = startingOn(days, TODAY);
        assertThat(today.income()).isEqualByComparingTo("0");
        assertThat(today.spending()).isEqualByComparingTo("0");
        assertThat(today.savedSoFar()).isEqualByComparingTo("0");
        assertThat(days.subList(25, 31)).allSatisfy(IncomeSpendingBucketsTest::assertEmpty);
    }

    @Test
    void theWeekHoldingTodayCounts() {
        List<Bucket> weeks =
                IncomeSpendingBuckets.fromDays(
                        range("this_quarter"),
                        List.of(flow(day(12, 21), "100", "0"), flow(TODAY, "0", "40")));

        Bucket thisWeek = startingOn(weeks, day(12, 21));
        assertThat(thisWeek.end()).isEqualTo(day(12, 27));
        assertThat(thisWeek.income()).isEqualByComparingTo("100");
        assertThat(thisWeek.spending()).isEqualByComparingTo("40");
        assertEmpty(startingOn(weeks, day(12, 28)));
    }

    @Test
    void savedSoFarAddsUpAcrossBuckets() {
        List<Bucket> days =
                IncomeSpendingBuckets.fromDays(
                        range("last_month"),
                        List.of(
                                flow(day(11, 2), "100", "0"),
                                flow(day(11, 3), "0", "30"),
                                flow(day(11, 5), "0", "90")));

        assertThat(days.subList(1, 5))
                .extracting(Bucket::savedSoFar)
                .containsExactly(
                        new BigDecimal("100.00"),
                        new BigDecimal("70.00"),
                        new BigDecimal("70.00"),
                        new BigDecimal("-20.00"));
    }

    @Test
    void aRefundDayRaisesSavedSoFar() {
        List<Bucket> days =
                IncomeSpendingBuckets.fromDays(
                        range("last_month"),
                        List.of(flow(day(11, 2), "0", "10"), flow(day(11, 3), "0", "-25")));

        Bucket refund = startingOn(days, day(11, 3));
        assertThat(refund.spending()).isEqualByComparingTo("-25");
        assertThat(refund.saved()).isEqualByComparingTo("25");
        assertThat(refund.savedSoFar()).isEqualByComparingTo("15");
    }

    @Test
    void daysAndWeeksHaveNoSavingsRate() {
        List<DayFlow> flows = List.of(flow(day(11, 2), "100", "30"));

        assertThat(IncomeSpendingBuckets.fromDays(range("last_month"), flows))
                .allSatisfy(b -> assertThat(b.savingsRate()).isNull());
        assertThat(IncomeSpendingBuckets.fromDays(range("this_quarter"), flows))
                .allSatisfy(b -> assertThat(b.savingsRate()).isNull());
    }

    @Test
    void monthsAreCutAtTheRangeAndKeepTheirSavingsRate() {
        List<Bucket> months =
                IncomeSpendingBuckets.fromMonths(
                        range("custom:2026-03-10..2026-07-20"),
                        List.of(
                                total("2026-03", CategoryKind.INCOME, "200"),
                                total("2026-03", CategoryKind.SPENDING, "-50"),
                                total("2026-04", CategoryKind.TRANSFER, "-500"),
                                total("2026-04", CategoryKind.SPENDING, "-30")));

        assertThat(months).hasSize(5);
        assertThat(months.get(0).start()).isEqualTo(day(3, 10));
        assertThat(months.get(0).end()).isEqualTo(day(3, 31));
        assertThat(months.get(0).savingsRate()).isEqualTo(75);
        assertThat(months.get(1).savingsRate()).isNull();
        assertThat(months.get(1).savedSoFar()).isEqualByComparingTo("120");
        assertThat(months.getLast().end()).isEqualTo(day(7, 20));
    }

    @Test
    void yearsAddUpTheirMonths() {
        List<Bucket> years =
                IncomeSpendingBuckets.fromMonths(
                        range("custom:2022-06-15..2026-12-25"),
                        List.of(
                                total("2022-07", CategoryKind.SPENDING, "-20"),
                                total("2023-02", CategoryKind.INCOME, "1000"),
                                total("2023-02", CategoryKind.SPENDING, "-1000"),
                                total("2023-09", CategoryKind.INCOME, "3000")));

        assertThat(years).hasSize(5);
        assertThat(years.get(0).start()).isEqualTo(LocalDate.of(2022, 6, 15));
        assertThat(years.get(0).end()).isEqualTo(LocalDate.of(2022, 12, 31));
        assertThat(years.get(0).savingsRate()).isNull();
        assertThat(years.get(1).income()).isEqualByComparingTo("4000");
        assertThat(years.get(1).savingsRate()).isEqualTo(75);
        assertThat(years.getLast().start()).isEqualTo(day(1, 1));
        assertThat(years.getLast().end()).isEqualTo(TODAY);
    }

    private static MonthCategoryTotal total(String month, CategoryKind kind, String amount) {
        return new MonthCategoryTotal(
                YearMonth.parse(month), "any.key", kind, new BigDecimal(amount));
    }
}
